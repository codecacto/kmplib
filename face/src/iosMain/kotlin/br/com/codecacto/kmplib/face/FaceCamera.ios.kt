@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.cinterop.BetaInteropApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package br.com.codecacto.kmplib.face

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import br.com.codecacto.kmplib.core.util.AppLogger
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureInput
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPreset640x480
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureVideoOrientationPortrait
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.defaultDeviceWithDeviceType
import platform.CoreFoundation.CFRetain
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetPixelFormatType
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferRef
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSNumber
import platform.UIKit.UIView
import platform.Vision.VNDetectFaceLandmarksRequest
import platform.Vision.VNDetectFaceRectanglesRequest
import platform.Vision.VNDetectFaceRectanglesRequestRevision3
import platform.Vision.VNFaceLandmarkRegion2D
import platform.Vision.VNFaceObservation
import platform.Vision.VNImageRequestHandler
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create

private const val TAG = "KmpLibFace"

/** AVFoundation na câmera da frente, com o Vision em cima de cada quadro. O simulador não tem câmera. */
@Composable
internal actual fun PlatformFaceCamera(machine: FaceCaptureMachine, modifier: Modifier) {
    val camera = remember(machine) { FaceCameraSession(machine) }
    DisposableEffect(camera) {
        camera.start()
        onDispose { camera.stop() }
    }
    UIKitView(factory = { camera.view }, modifier = modifier)
}

/** A prévia no tamanho e na orientação da tela. Espelhada pelo próprio sistema, como toda câmera da frente. */
private class FacePreviewView(session: AVCaptureSession) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val previewLayer = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    /** Lida pela fila de análise, que não pode tocar no UIKit. */
    @Volatile
    var orientation: Long = AVCaptureVideoOrientationPortrait
        private set

    init {
        layer.addSublayer(previewLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        previewLayer.setFrame(bounds)
        // Os valores de orientação da interface e do vídeo coincidem de 1 a 4.
        orientation = window?.windowScene?.interfaceOrientation?.takeIf { it in 1L..4L } ?: AVCaptureVideoOrientationPortrait
        previewLayer.connection?.let { if (it.isVideoOrientationSupported()) it.videoOrientation = orientation }
    }
}

private class FaceCameraSession(private val machine: FaceCaptureMachine) {
    private val session = AVCaptureSession()
    private val sessionQueue = dispatch_queue_create("br.com.codecacto.kmplib.face.session", null)
    private val analysisQueue = dispatch_queue_create("br.com.codecacto.kmplib.face.analysis", null)

    val view: FacePreviewView by lazy { FacePreviewView(session) }

    /** Retido aqui: o `setSampleBufferDelegate` não garante referência forte. */
    private val delegate = FaceFrameDelegate(machine) { view.orientation }

    @Volatile
    private var stopped = false

    fun start() {
        // Cria a vista na thread principal; a fila de análise só lê a orientação guardada nela.
        view
        if (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) != AVAuthorizationStatusAuthorized) {
            machine.unavailable(FaceUnavailableReason.CAMERA_PERMISSION_MISSING)
            return
        }
        // `startRunning` bloqueia: a Apple pede uma fila própria.
        dispatch_async(sessionQueue) { configure() }
    }

    private fun configure() {
        if (stopped) return
        val device = AVCaptureDevice.defaultDeviceWithDeviceType(
            AVCaptureDeviceTypeBuiltInWideAngleCamera,
            AVMediaTypeVideo,
            AVCaptureDevicePositionFront,
        ) ?: return machine.unavailable(FaceUnavailableReason.NO_CAMERA)

        session.beginConfiguration()
        if (session.canSetSessionPreset(AVCaptureSessionPreset640x480)) session.sessionPreset = AVCaptureSessionPreset640x480
        val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
        val output = AVCaptureVideoDataOutput()
        output.alwaysDiscardsLateVideoFrames = true
        val formatKey = CFBridgingRelease(CFRetain(kCVPixelBufferPixelFormatTypeKey))
        output.videoSettings = mapOf<Any?, Any?>(formatKey to NSNumber(unsignedInt = kCVPixelFormatType_32BGRA))
        val accepted = input != null && session.canAddInput(input) && session.canAddOutput(output)
        if (accepted && input != null) {
            session.addInput(input)
            output.setSampleBufferDelegate(delegate, queue = analysisQueue)
            session.addOutput(output)
        }
        session.commitConfiguration()
        if (!accepted) {
            AppLogger.w(TAG, "A sessão da câmera do rosto recusou a entrada ou a saída.")
            machine.unavailable(FaceUnavailableReason.CAMERA_FAILED)
            return
        }
        session.startRunning()
    }

    fun stop() {
        stopped = true
        delegate.stopped = true
        dispatch_async(sessionQueue) {
            session.stopRunning()
            session.beginConfiguration()
            session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
            session.outputs.filterIsInstance<AVCaptureOutput>().forEach { session.removeOutput(it) }
            session.commitConfiguration()
        }
        // Na fila da análise: só apaga depois que o quadro em andamento terminar.
        dispatch_async(analysisQueue) { machine.release() }
    }
}

/** Recebe os quadros na fila de análise, um por vez; os atrasados o sistema descarta. */
private class FaceFrameDelegate(
    private val machine: FaceCaptureMachine,
    private val orientation: () -> Long,
) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {

    @Volatile
    var stopped = false

    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputSampleBuffer: CMSampleBufferRef?,
        fromConnection: AVCaptureConnection,
    ) {
        if (stopped) return
        val wanted = orientation()
        val mirrored = fromConnection.isVideoMirroringSupported() && fromConnection.videoMirrored
        if (fromConnection.videoOrientation != wanted || mirrored) {
            // O AVFoundation passa a entregar o quadro já em pé e sem espelho; este ainda veio na posição antiga.
            if (fromConnection.isVideoOrientationSupported()) fromConnection.videoOrientation = wanted
            if (fromConnection.isVideoMirroringSupported()) {
                fromConnection.automaticallyAdjustsVideoMirroring = false
                fromConnection.videoMirrored = false
            }
            return
        }
        val pixels = CMSampleBufferGetImageBuffer(didOutputSampleBuffer ?: return) ?: return
        autoreleasepool { analyze(pixels) }
    }

    private fun analyze(pixels: CVPixelBufferRef) {
        if (CVPixelBufferGetPixelFormatType(pixels) != kCVPixelFormatType_32BGRA) return
        val faces = detect(pixels) ?: return
        if (CVPixelBufferLockBaseAddress(pixels, kCVPixelBufferLock_ReadOnly) != 0) return
        try {
            val base = CVPixelBufferGetBaseAddress(pixels) ?: return
            val frame = BgraFaceFrame(
                data = base.reinterpret(),
                width = CVPixelBufferGetWidth(pixels).toInt(),
                height = CVPixelBufferGetHeight(pixels).toInt(),
                rowStride = CVPixelBufferGetBytesPerRow(pixels).toInt(),
            )
            machine.onFrame(frame, faces)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Quadro do rosto ignorado (${e::class.simpleName}).")
        } finally {
            CVPixelBufferUnlockBaseAddress(pixels, kCVPixelBufferLock_ReadOnly)
        }
    }

    /** `null` = o Vision falhou neste quadro (não é o mesmo que "sem rosto"). */
    private fun detect(pixels: CVPixelBufferRef): DetectedFaces? {
        val handler = VNImageRequestHandler(cVPixelBuffer = pixels, options = emptyMap<Any?, Any?>())
        // A revisão 3 (iOS 15) é a que calcula os três ângulos.
        val rectangles = VNDetectFaceRectanglesRequest()
        rectangles.setRevision(VNDetectFaceRectanglesRequestRevision3)
        if (!handler.performRequests(listOf(rectangles), error = null)) return null
        val found = rectangles.results?.filterIsInstance<VNFaceObservation>().orEmpty()
        val face = found.maxByOrNull { it.boundingBox.useContents { size.width } } ?: return DetectedFaces(count = 0)

        val request = VNDetectFaceLandmarksRequest()
        request.setInputFaceObservations(listOf(face))
        if (!handler.performRequests(listOf(request), error = null)) return null
        val detailed = request.results?.firstOrNull() as? VNFaceObservation

        val width = CVPixelBufferGetWidth(pixels).toDouble()
        val height = CVPixelBufferGetHeight(pixels).toDouble()
        val shape = detailed?.let { readShape(it, width, height) }
        return DetectedFaces(
            count = found.size,
            // O Vision mede de baixo para cima, de 0 a 1.
            box = face.boundingBox.useContents {
                FaceBox(
                    left = (origin.x * width).toFloat(),
                    top = ((1.0 - origin.y - size.height) * height).toFloat(),
                    right = ((origin.x + size.width) * width).toFloat(),
                    bottom = ((1.0 - origin.y) * height).toFloat(),
                )
            },
            yawDegrees = face.yaw.degrees(),
            pitchDegrees = face.pitch.degrees(),
            rollDegrees = face.roll.degrees(),
            eyeOpenness = shape?.eyeOpenness,
            landmarks = shape?.landmarks,
        )
    }

    private class FaceShape(val landmarks: FaceLandmarks, val eyeOpenness: Float?)

    private fun readShape(face: VNFaceObservation, width: Double, height: Double): FaceShape? {
        val regions = face.landmarks ?: return null
        val eyeA = regions.leftEye.points(width, height)
        val eyeB = regions.rightEye.points(width, height)
        val nose = regions.nose.points(width, height)
        val lips = regions.outerLips.points(width, height)
        if (eyeA.isEmpty() || eyeB.isEmpty() || nose.isEmpty() || lips.isEmpty()) return null
        val centerA = eyeA.center()
        val centerB = eyeB.center()
        val axisX = centerB.x - centerA.x
        val axisY = centerB.y - centerA.y
        val landmarks = FaceLandmarks.of(
            eyeA = centerA,
            eyeB = centerB,
            nose = nose.center(),
            // Cantos da boca = os extremos do contorno dos lábios.
            mouthA = lips.minBy { it.x },
            mouthB = lips.maxBy { it.x },
        )
        val opennessA = eyeOpennessFromContour(eyeA, axisX, axisY)
        val opennessB = eyeOpennessFromContour(eyeB, axisX, axisY)
        return FaceShape(landmarks, if (opennessA != null && opennessB != null) minOf(opennessA, opennessB) else null)
    }
}

private fun NSNumber?.degrees(): Float = ((this?.doubleValue ?: 0.0) * 180.0 / PI).toFloat()

private fun List<FacePoint>.center(): FacePoint =
    FacePoint(sumOf { it.x.toDouble() }.toFloat() / size, sumOf { it.y.toDouble() }.toFloat() / size)

private fun VNFaceLandmarkRegion2D?.points(width: Double, height: Double): List<FacePoint> {
    val region = this ?: return emptyList()
    val points = region.pointsInImageOfSize(CGSizeMake(width, height)) ?: return emptyList()
    return List(region.pointCount.toInt()) { i -> FacePoint(points[i].x.toFloat(), (height - points[i].y).toFloat()) }
}

/** O `CVPixelBuffer` BGRA travado, já em pé. */
private class BgraFaceFrame(
    private val data: CPointer<UByteVar>,
    override val width: Int,
    override val height: Int,
    private val rowStride: Int,
) : FaceFrame {
    override fun luma(x: Int, y: Int): Int {
        val i = y * rowStride + x * 4
        return (data[i].toInt() * 114 + data[i + 1].toInt() * 587 + data[i + 2].toInt() * 299) / 1000
    }

    override fun copyRgb(): RgbImage {
        val bytes = ByteArray(width * height * 3)
        var out = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * rowStride + x * 4
                bytes[out++] = data[i + 2].toByte()
                bytes[out++] = data[i + 1].toByte()
                bytes[out++] = data[i].toByte()
            }
        }
        return RgbImage(width, height, bytes)
    }
}
