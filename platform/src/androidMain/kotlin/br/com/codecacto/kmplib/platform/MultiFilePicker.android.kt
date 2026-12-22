package br.com.codecacto.kmplib.platform

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.rest.StreamingMultipartPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MULTI_TAG = "MultiFilePicker"

@KmpLibPlatformInternalApi
@Composable
actual fun rememberMultiFilePickerDelivering(
    mimeTypes: List<String>,
    allowMultiple: Boolean,
    deliveryFor: () -> ((List<PickedFile>) -> Unit),
): () -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // O seletor volta depois de uma recomposição qualquer: entregar ao callback ATUAL, não ao da
    // primeira composição (que pode ter capturado um ViewModel/estado antigo).
    val destino by rememberUpdatedState(deliveryFor)

    fun entregarUris(uris: List<Uri>) {
        // Agora, antes da consulta ao provedor: durante ela a pessoa pode abrir o seletor de novo.
        val entregar = destino()
        if (uris.isEmpty()) {
            entregar(emptyList())
            return
        }
        // Nome/tipo/tamanho são consultas ao provedor (pode ser a nuvem): fora da thread principal.
        scope.launch {
            val arquivos = withContext(Dispatchers.IO) { uris.map { pickedFileOf(context, it) } }
            entregar(arquivos)
        }
    }

    val launcherVarios = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> -> entregarUris(uris) }

    // Um só (2.332.0): `OpenDocument` é o mesmo seletor do sistema, sem a seleção múltipla.
    val launcherUm = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> entregarUris(listOfNotNull(uri)) }

    return {
        val tipos = mimeTypes
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("*/*") }
            .toTypedArray()
        if (allowMultiple) launcherVarios.launch(tipos) else launcherUm.launch(tipos)
    }
}

private fun pickedFileOf(context: Context, uri: Uri): PickedFile {
    val nome = runCatching { getFileName(context, uri) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "arquivo"
    val tipo = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
    val tamanho = queryDeclaredSize(context, uri)
    // Em fluxo: a mesma leitura do `fromLocalFile` do core (ContentResolver + tamanho pelo descritor,
    // que é exato; o OpenableColumns.SIZE do provedor nem sempre é).
    val referencia = uri.toString()
    val fluxo = PickedFileStream { campo, arquivo, mime ->
        StreamingMultipartPart.fromLocalFile(campo, referencia, arquivo, mime)
    }
    return PickedFile(name = nome, mimeType = tipo, sizeBytes = tamanho, stream = fluxo, reader = { maxBytes ->
        try {
            withContext(Dispatchers.IO) { readFileFromUri(context, uri, maxBytes) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // `readFileFromUri` já devolve desfecho para toda falha de leitura; isto é a última
            // linha (permissão revogada no meio, provedor morto) — nunca lançar para a tela.
            AppLogger.w(MULTI_TAG, "não foi possível ler o arquivo escolhido: ${e::class.simpleName}")
            FilePickResult.Failed(nome, FilePickFailure.Unreadable)
        }
    })
}
