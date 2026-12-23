# kmplib-face: conferência do rosto no próprio aparelho

Detecta o rosto, orienta o enquadramento, pede uma ação sorteada (prova de vida), gera uma assinatura numérica e compara. Tudo
no aparelho, sem internet. Android e iPhone. Módulo **opt-in**: não está no umbrella.

> **Estado: escrito, nunca compilado nem executado.** Não há versão publicada, o modelo não vem junto e nenhum limite foi
> medido em aparelho. Não ligue para cliente antes da lista "O que medir".

## Uso

```kotlin
// 1. Uma vez, na abertura do recurso. Sem o arquivo do modelo, responde "indisponível"; nunca simula.
val modelo = FaceModel(FaceModels.sFace()) { Res.readBytes("files/sface.onnx") }
when (val r = FaceEngine.load(modelo)) {
    is FaceAvailability.Available -> motor = r.engine
    is FaceAvailability.Unavailable -> seguirSemRosto(r.reason)
}

// 2. Na tela, DEPOIS de pedir a permissão de câmera.
val captura = rememberFaceCaptureController(motor, FaceCaptureMode.VERIFY)
val estado by captura.state.collectAsState()
FaceCameraPreview(captura, Modifier.fillMaxSize())
// Guiding(issues) e Challenge(action, returning): as frases são do app.

// 3. Conferência (um com um) e procura na lista (totem).
val cadastro = FaceSignature.fromBase64(dto.assinatura, dto.modeloVersao)
when (val c = motor.matcher.compare(cadastro, estado.signature)) {
    is FaceComparison.Compared -> enviar(similaridade = c.score)   // 0,70 = corte do modelo
    FaceComparison.DifferentModel -> pedirNovoCadastro()
}
motor.matcher.bestMatch(estado.signature, pessoas)                  // Found, Ambiguous ou NotFound
```

- **Cadastro:** `FaceCaptureMode.ENROLL` tira 3 fotos (1 antes e 2 depois do desafio), confere que são da mesma pessoa e entrega a
  média já pronta. `signature.toBase64()` = 128 float32 **little-endian**, 512 bytes. Quem ler do outro lado usa a mesma ordem.
- **Limiar:** `score` está na escala do produto (0,70 = corte recomendado do modelo). Não é porcentagem de certeza.
- **Não conferiu:** `Completed.photo` ou `Failed.photo` (pode ser nula). `photo.toJpeg()` fora da thread de tela, envie e `photo.close()`.
- **Memória:** assinatura e foto entregues são do app; chame `clear()` e `close()`. O resto a lib zera sozinha, inclusive ao sair da tela.
- **Permissão:** a lib não declara nem pede. Android: `CAMERA` no manifesto do app; iPhone: `NSCameraUsageDescription`. Sem ela o estado é
  `Unavailable(CAMERA_PERMISSION_MISSING)`; concedida depois, componha a prévia de novo.
- **Dependências:** não depende de `kmplib-camera`, que traria leitura de texto e de código de barras.

## O que ele não garante

- **Não segura vídeo bem feito**, máscara de qualidade nem aplicativo adulterado. A ação sorteada segura foto impressa e foto na tela, e só.
  O resultado decide "conferiu" ou "uma pessoa olha"; nunca serve para negar sozinho.
- **A precisão varia conforme o grupo** (tom de pele, idade, sexo), a luz, óculos, capacete e barba. Não medimos.
- **O limiar não é nosso.** 0,363 é o cosseno publicado no tutorial do OpenCV para o conjunto LFW, com outro detector e 5 pontos. O mesmo
  tutorial dá 0,275 a 0,340 em outros conjuntos: depende da foto. Por isso `cutoffMeasured = false`.
- **Procurar em lista erra mais do que comparar um com um**, e piora com o tamanho da lista. Gêmeos e parentes podem conferir.
- **Recorte com 4 pontos**, não 5: o quinto do OpenCV é a ponta do nariz, e o ML Kit devolve a base.
- **A assinatura é dado biométrico** (LGPD, dado sensível), mesmo sem imagem.
- A foto fica em memória gerenciada: a lib zera os vetores dela, mas cópias internas do sistema, da câmera e do codificador JPEG não estão
  sob controle dela.
- **O ML Kit manda métricas de uso ao Google** (aparelho, app, tempo, erro; não a imagem nem o resultado) e traz as permissões `INTERNET` e
  `ACCESS_NETWORK_STATE`. Tem de constar na Política e na declaração de dados do app na loja.

## O modelo

SFace, do OpenCV Zoo. **Não baixe para o repositório da lib**: o arquivo é do app.

```bash
C=eb9f4f2d4b79b58e5513b5d25d5f0243a8357bf4
curl -L -o sface.onnx https://github.com/opencv/opencv_zoo/raw/$C/models/face_recognition_sface/face_recognition_sface_2021dec.onnx
echo "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79  sface.onnx" | sha256sum -c   # 38.696.353 bytes
```

- **Android:** o `.onnx` oficial, sem conversão, no ONNX Runtime (só CPU).
- **iPhone:** `.mlmodel` do tipo `neuralnetwork`, gerado por `ferramentas/converter_sface.py`; `FaceModels.sFace(iosFile = FaceModelFile(…))`
  com o SHA-256 que o script imprime. A Apple recomenda `mlprogram`; ficamos no formato antigo porque é um arquivo só e carrega da
  memória, sem gravar em disco. Está em manutenção: reavaliar se a Apple o retirar.
- **Prova de igualdade obrigatória** (`converter_sface.py comparar`, no Mac) antes de passar o `iosFile`: quem cadastra no celular e
  confere no tablet de outra marca depende disso. Se não forem iguais, versão diferente em cada plataforma.
- **A versão int8** (9,9 MB) não serve de atalho: é outro modelo, com outra versão e outro corte.
- Mudou arquivo, conversão ou recorte: mude `FaceModelDescriptor.version`. Todo mundo recadastra.

### Licença: falta conferir antes de embarcar
- [ ] O README do OpenCV Zoo põe os arquivos da pasta sob Apache 2.0. Guardar cópia da licença e creditar no app ("Licenças de código aberto").
- [ ] O repositório original (`github.com/zhongyy/SFace`) **não declara licença** no GitHub. Confirmar por escrito com o OpenCV ou com a autora
  que os pesos podem ter uso comercial.
- [ ] O artigo treina com CASIA-WebFace, VGGFace2 e MS-Celeb-1M. Descobrir qual gerou ESTE arquivo e que restrição o conjunto traz (a Microsoft
  retirou o MS-Celeb-1M do ar). É decisão jurídica, não nossa.

## O que medir em aparelho antes de ligar para cliente
1. Compila e abre: Android em release com R8, e iPhone de verdade (o simulador não tem câmera).
2. Quadro em pé e sem espelho nas 4 posições, em celular e em tablet; "vire à esquerda" confere com a esquerda da pessoa.
3. Piscar: quantos quadros por segundo em Android de entrada, e quantas piscadas normais se perdem.
4. Faixa de abertura do olho no iPhone (`CLOSED_EYE` e `OPEN_EYE` são estimativa), com óculos de grau e olhos de formatos variados.
5. Limites de luz, nitidez, tamanho e giro, em sala escura, contraluz e sol.
6. Tempo de carregar o modelo, tempo por rosto e memória. Tamanho do app com e sem o módulo.
7. Cosseno entre Android e iPhone para a MESMA pessoa, e entre `.onnx` e `.mlmodel`.
8. Corte: pares da mesma pessoa e de pessoas diferentes, com voluntários que autorizaram. Erro **por grupo**, não só a média. Só então
   `cutoffMeasured = true`, e versão nova se o recorte mudar.
9. Lista do totem: erro com 50, 200 e 1.000 pessoas; nota e margem mínimas para esse uso.
10. Ataques: foto impressa, foto e vídeo na tela, troca de pessoa no meio, foto inclinada.
11. O log do aparelho durante uma captura inteira: nenhum dado do rosto.

## Conferido na documentação e não conferido
**Conferido:** classes e métodos do ML Kit 16.1.7, CameraX 1.4.2 e ONNX Runtime 1.26.0 (nos próprios `.aar`/`.jar`); Vision, Core ML, AVFoundation
e CoreGraphics (na documentação da Apple e na ligação do Kotlin/Native 2.3.0); recorte e corte do SFace (código e tutorial do OpenCV).

**Não conferido:**
- que `MLModelAsset` aceita da memória um `.mlmodel` do tipo `neuralnetwork` (a página da Apple só fala em "especificação em memória");
- que o `onnx2torch` e o `coremltools` convertem este arquivo;
- que o AVFoundation entrega o quadro da frontal girado e sem espelho em iPad e em iPhone novo (a API usada está marcada como antiga desde o iOS 17);
- que o Vision calcula os três ângulos em todo quadro (sem eles, a virada de cabeça não é reconhecida);
- a regra de R8 do ONNX Runtime: o `.aar` não traz nenhuma, e a nossa mantém o pacote inteiro.
