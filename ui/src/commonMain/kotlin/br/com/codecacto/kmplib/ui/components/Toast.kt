package br.com.codecacto.kmplib.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Tipo de toast
 */
enum class ToastType {
    SUCCESS,
    ERROR,
    WARNING,
    INFO
}

/**
 * A **aparência** do toast.
 *
 * [PILL] é o desenho original: pílula sólida colorida com texto branco. [BANNER] desenha o
 * [AppBanner] correspondente ao tipo — o mesmo cartão informativo que as telas já usam para dizer
 * "salvo", só que flutuando (opaco, com sombra, abaixo da barra do topo) e sumindo sozinho.
 *
 * A opção existe porque as duas coisas são pedidas juntas o tempo todo: *"quero um toast, mas com o
 * layout daquele cartãozinho"* (fundador, NeuroCoreX, 22/ago/2026). Sem ela, a saída era um
 * `AppBanner` no meio da coluna, que ocupa espaço permanente para uma confirmação de dois segundos —
 * ou uma pílula que não parece com o resto do produto.
 */
enum class ToastStyle {
    PILL,
    BANNER,
}

/**
 * Dados de configuração do toast
 */
data class ToastData(
    val message: String,
    val type: ToastType = ToastType.INFO,
    val duration: Long = 3000L,
    /** Um título curto acima da mensagem. Só o estilo [ToastStyle.BANNER] o desenha. */
    val title: String? = null,
)

/**
 * State holder para Toast
 */
class ToastState {
    private val _currentToast = mutableStateOf<ToastData?>(null)
    val currentToast: State<ToastData?> = _currentToast

    fun showToast(data: ToastData) {
        _currentToast.value = data
    }

    fun hideToast() {
        _currentToast.value = null
    }

    // Helpers
    fun showSuccess(message: String, duration: Long = 3000L, title: String? = null) {
        showToast(ToastData(message, ToastType.SUCCESS, duration, title))
    }

    fun showError(message: String, duration: Long = 3000L, title: String? = null) {
        showToast(ToastData(message, ToastType.ERROR, duration, title))
    }

    fun showWarning(message: String, duration: Long = 3000L, title: String? = null) {
        showToast(ToastData(message, ToastType.WARNING, duration, title))
    }

    fun showInfo(message: String, duration: Long = 3000L, title: String? = null) {
        showToast(ToastData(message, ToastType.INFO, duration, title))
    }
}

/**
 * Remember ToastState
 */
@Composable
fun rememberToastState(): ToastState {
    return remember { ToastState() }
}

/**
 * Componente de Toast
 *
 * @param toastState Estado do toast
 * @param modifier Modificador customizado
 * @param topPadding Distância do topo, depois da área segura. Sem valor: 16 dp na [ToastStyle.PILL]; no
 *   [ToastStyle.BANNER], abaixo da barra do topo (64 dp + 8), porque o cartão ocupa a largura toda e cobriria a seta de
 *   voltar. Com `respeitarBarraDeStatus = false` (host dentro do conteúdo), 16 dp nos dois. Barra mais alta: informe.
 */
@Composable
fun ToastHost(
    toastState: ToastState,
    modifier: Modifier = Modifier,
    topPadding: Dp = Dp.Unspecified,
    /** [ToastStyle.PILL] (padrão, o desenho de sempre) ou [ToastStyle.BANNER]. */
    style: ToastStyle = ToastStyle.PILL,
    /**
     * Desconta a barra de status / notch / Dynamic Island antes do [topPadding] (2.208.0).
     *
     * Antes o host só aplicava `topPadding` (16dp) a partir do topo da JANELA: montado na raiz do
     * app — que é onde ele deve morar —, o toast nascia **por cima da câmera do iPhone**, meio
     * escondido e ilegível (Mirassol Conectado, 16/set/2026). `false` só para quem monta o host
     * dentro de um conteúdo que já descontou a barra de status.
     */
    respeitarBarraDeStatus: Boolean = true,
) {
    val toast = toastState.currentToast.value

    // Auto-hide após duration
    LaunchedEffect(toast) {
        toast?.let {
            delay(it.duration)
            toastState.hideToast()
        }
    }

    // O cartão desliza só o vão até a barra: vindo de mais alto, passaria por cima da seta de voltar.
    val vao = with(LocalDensity.current) { BannerGap.roundToPx() }
    val deslize: (Int) -> Int = { altura -> if (style == ToastStyle.BANNER) -vao else -altura }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (respeitarBarraDeStatus) {
                    Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                } else {
                    Modifier
                },
            )
            .padding(top = toastTopPadding(topPadding, style, respeitarBarraDeStatus)),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = slideInVertically(
                initialOffsetY = deslize,
                animationSpec = tween(300)
            ) + fadeIn(animationSpec = tween(300)),
            exit = slideOutVertically(
                targetOffsetY = deslize,
                animationSpec = tween(300)
            ) + fadeOut(animationSpec = tween(300))
        ) {
            toast?.let {
                when (style) {
                    ToastStyle.PILL -> ToastContent(message = it.message, type = it.type)
                    // O MESMO componente das telas, com a largura contida: esticado de ponta a
                    // ponta ele deixa de parecer um aviso flutuante e passa a parecer parte da
                    // página, que é justamente o que o toast não é.
                    ToastStyle.BANNER -> FloatingBanner(
                        message = it.message,
                        title = it.title,
                        tone = it.type.paraTom(),
                        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp),
                    )
                }
            }
        }
    }
}

/** Altura da barra do topo do Material (a da [AppTopBar]). */
private val TopBarHeight = 64.dp
private val BannerGap = 8.dp

internal fun toastTopPadding(informado: Dp, style: ToastStyle, descontaAreaSegura: Boolean): Dp = when {
    informado.isSpecified -> informado
    style == ToastStyle.BANNER && descontaAreaSegura -> TopBarHeight + BannerGap
    else -> 16.dp
}

/** O tom do `AppBanner` equivalente — o mapa entre os dois vocabulários, num lugar só. */
private fun ToastType.paraTom(): StatusTone = when (this) {
    ToastType.SUCCESS -> StatusTone.SUCCESS
    ToastType.ERROR -> StatusTone.DANGER
    ToastType.WARNING -> StatusTone.WARNING
    ToastType.INFO -> StatusTone.INFO
}

/**
 * Conteúdo visual do Toast
 */
@Composable
private fun ToastContent(
    message: String,
    type: ToastType
) {
    val (icon, backgroundColor, iconColor) = when (type) {
        ToastType.SUCCESS -> Triple(
            Icons.Default.CheckCircle,
            // Tons 700: com texto branco dão contraste ≥ 4,5:1 (WCAG AA). Os 500 de antes (#10B981,
            // #F59E0B…) ficavam entre 2:1 e 3:1 — "a cor está muito clara, não dá para ler"
            // (fundador, Mirassol Conectado, 16/set/2026).
            Color(0xFF047857),
            Color.White
        )
        ToastType.ERROR -> Triple(
            Icons.Default.Error,
            Color(0xFFB91C1C),
            Color.White
        )
        ToastType.WARNING -> Triple(
            Icons.Default.Warning,
            Color(0xFFB45309),
            Color.White
        )
        ToastType.INFO -> Triple(
            Icons.Default.Info,
            Color(0xFF1D4ED8),
            Color.White
        )
    }

    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 560.dp)
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(12.dp))
            .background(
                color = backgroundColor,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(24.dp)
        )

        Text(
            text = message,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
