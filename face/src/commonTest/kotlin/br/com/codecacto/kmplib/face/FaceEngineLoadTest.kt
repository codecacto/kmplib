package br.com.codecacto.kmplib.face

import br.com.codecacto.kmplib.core.crypto.sha256Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest

class FaceEngineLoadTest {
    private val bytes = "modelo".encodeToByteArray()
    private val file = FaceModelFile(sha256Hex(bytes), bytes.size.toLong())
    private var created = 0

    private suspend fun load(
        descriptor: FaceModelDescriptor = descriptor(android = file),
        platform: FacePlatform = FacePlatform.ANDROID,
        supported: Boolean = true,
        embedder: () -> FaceEmbedder? = { FakeEmbedder(mutableListOf()) },
        read: suspend () -> ByteArray = { bytes },
    ): FaceAvailability = loadFaceEngine(FaceModel(descriptor, read), platform, supported) {
        created++
        embedder()
    }

    private fun assertUnavailable(reason: FaceUnavailableReason, actual: FaceAvailability) =
        assertEquals(FaceAvailability.Unavailable(reason), actual)

    @Test
    fun arquivoConferidoCarrega() = runTest {
        assertEquals(VERSION, assertIs<FaceAvailability.Available>(load()).engine.modelVersion)
    }

    @Test
    fun semModeloRespondeIndisponivelSemTentarCarregar() = runTest {
        assertUnavailable(FaceUnavailableReason.MODEL_MISSING, load(platform = FacePlatform.IOS))
        assertUnavailable(FaceUnavailableReason.MODEL_MISSING, load(read = { error("não existe") }))
        assertEquals(0, created)
    }

    @Test
    fun arquivoTrocadoNaoChegaAoMotor() = runTest {
        assertUnavailable(FaceUnavailableReason.MODEL_CORRUPTED, load(read = { "modelx".encodeToByteArray() }))
        assertUnavailable(FaceUnavailableReason.MODEL_CORRUPTED, load(read = { bytes + 1 }))
        assertUnavailable(FaceUnavailableReason.MODEL_CORRUPTED, load(descriptor(android = FaceModelFile("", 6))))
        assertEquals(0, created)
    }

    @Test
    fun sistemaAntigoEMotorQueFalhaTemMotivoProprio() = runTest {
        assertUnavailable(FaceUnavailableReason.SYSTEM_TOO_OLD, load(supported = false))
        assertUnavailable(FaceUnavailableReason.ENGINE_FAILED, load(embedder = { null }))
        assertUnavailable(FaceUnavailableReason.ENGINE_FAILED, load(embedder = { throw IllegalStateException("x") }))
    }

    @Test
    fun cancelamentoNaoViraIndisponivel() = runTest {
        assertFailsWith<CancellationException> { load(read = { throw CancellationException("saiu da tela") }) }
    }

    @Test
    fun modeloPublicadoNaoTrazArquivoDoIphone() {
        val model = FaceModels.sFace()
        assertEquals(null, model.iosFile)
        assertEquals(false, model.cutoffMeasured)
        assertEquals(64, model.androidFile?.sha256?.length)
    }
}
