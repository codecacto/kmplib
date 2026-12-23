# Textos prontos para quando a versão existir

Nada disto está nos documentos vivos. Troque `X.Y.0` pela versão e só publique as frases que já forem verdade.

## CHANGELOG.md

> ## X.Y.0 — `kmplib-face`: conferência do rosto no próprio aparelho (novo, opt-in) (AAAA-MM-DD)
>
> **Aditivo.** Nada muda para quem não declara o módulo: sem peso, permissão ou dependência nova no umbrella.
>
> - **Artefato novo `br.com.codecacto:kmplib-face`** (pacote `br.com.codecacto.kmplib.face`), FORA do umbrella. Android: CameraX, ML Kit Face
>   Detection 16.1.7 e ONNX Runtime 1.26.0. iPhone: AVFoundation, Vision e Core ML, sem ponte Swift. Não depende de `kmplib-camera`.
> - `FaceEngine.load(FaceModel)` confere o SHA-256 e responde `Available` ou `Unavailable(motivo)`; sem o arquivo do modelo, nada é simulado.
> - `rememberFaceCaptureController` + `FaceCameraPreview`: enquadramento, desafio sorteado (piscar, virar) e captura de cadastro (3 fotos) ou de
>   conferência. `FaceSignature`, `FaceEnrollment`, `FaceMatcher` (um com um e na lista) e `FaceSimilarityScale` (corte do modelo = 0,70).
> - **O modelo NÃO vem na lib**: o app o embarca (`face/README.md`, "O modelo").
> - **Limites:** não segura vídeo bem feito; precisão varia por grupo; o corte é o publicado pelo OpenCV, não o medido por nós.
> - **Provado:** (preencher com o que a compilação e os testes disserem). **Não provado:** (idem, a lista "O que medir").

## docs/pisos.yaml
Não entra: é aditivo.

## Catálogo: `SKILL.md`

Lista de artefatos:
> | `kmplib-face` | **`face`** (X.Y.0, OPT-IN) — conferência do rosto no aparelho: detecção, prova de vida, assinatura, comparação. **Não está no umbrella** e **não traz o modelo**. Ver `references/face.md` |

Tabela de módulos:
> | **face** (X.Y.0, `kmplib-face`, OPT-IN) | **CONFERÊNCIA DO ROSTO no aparelho; não escreva detector, piscada nem comparação de rosto no app:** `FaceEngine.load(FaceModel)` → `FaceAvailability`; `rememberFaceCaptureController(engine, FaceCaptureMode.ENROLL/VERIFY)` + `FaceCameraPreview`; `FaceCaptureState`; `FaceSignature.toBase64/fromBase64`; `FaceMatcher.compare/bestMatch`; `FaceSimilarityScale`; `FaceEnrollment.compose`. Não é o Face ID (`BiometricAuth`, que só diz que é o dono do celular) |

## Catálogo: `references/face.md`

> # face — conferência do rosto no próprio aparelho
> Artefato **`br.com.codecacto:kmplib-face`** (X.Y.0), pacote `br.com.codecacto.kmplib.face`. **OPT-IN.** Depende de `kmplib-core`.
>
> | Símbolo | O que é |
> |---|---|
> | `FaceModels.sFace(iosFile)` / `FaceModelDescriptor` / `FaceModel(descriptor, readBytes)` | qual modelo, com SHA-256, tamanho, corte e versão; os bytes vêm do app |
> | `FaceEngine.load(model)` → `FaceAvailability` | `Available(engine)` ou `Unavailable(FaceUnavailableReason)`: `MODEL_MISSING`, `MODEL_CORRUPTED`, `SYSTEM_TOO_OLD`, `ENGINE_FAILED`, `NO_CAMERA`, `CAMERA_PERMISSION_MISSING`, `CAMERA_FAILED` |
> | `rememberFaceCaptureController(engine, mode, config)` / `controller.state` / `restart()` | a captura; `ENROLL` = 3 fotos, `VERIFY` = 2 |
> | `FaceCameraPreview(controller, modifier)` | câmera da frente, sem moldura nem texto |
> | `FaceCaptureState` | `Preparing` · `Unavailable` · `Guiding(issues)` · `Challenge(action, returning, step, totalSteps)` · `Processing` · `Completed(signature, photo)` · `Failed(reason, photo?)` |
> | `FaceQualityPolicy` / `LivenessPolicy` / `FaceCaptureConfig` | limites, todos ajustáveis e **não medidos** |
> | `FaceSignature` | 128 números; `toBase64()` float32 little-endian; `clear()`; `toString` sem dados |
> | `engine.matcher` (`FaceMatcher`) | `compare` → `Compared(score, cosine)` ou `DifferentModel`; `bestMatch` → `Found`, `Ambiguous`, `NotFound` |
> | `FaceSimilarityScale(cutoff)` | cosseno para a escala do produto: corte = 0,70 |
> | `FacePhoto` | só na memória; `toJpeg()` e `close()` |
>
> **Armadilhas:** peça a permissão antes de compor; `clear()`/`close()` no que recebeu; versão diferente = recadastrar, nunca nota zero; não
> passe `iosFile` sem a prova de igualdade; declare as métricas do ML Kit na Política e na loja. Detalhe, modelo e medições: `face/README.md`.

## Mapa das bibliotecas (`docs/47-mapa-das-bibliotecas.md`)

"Preciso de…":
> | Conferir que a pessoa é ela mesma pelo rosto, no aparelho e sem internet (cadastro com 3 fotos, piscar ou virar sorteado, comparar com uma pessoa ou achar em uma lista) | face (≥ X.Y.0, opt-in) · `FaceEngine`, `FaceCameraPreview`, `FaceMatcher` | — | — (guarda só a assinatura; cada backend tem a sua rota) |

Seção da kmplib:
> | kmplib-face (opt-in) | Conferência do rosto no aparelho: enquadramento, prova de vida sorteada, assinatura e comparação. O modelo é do app (X.Y.0) | `FaceEngine`, `rememberFaceCaptureController`, `FaceCameraPreview`, `FaceSignature`, `FaceMatcher` | [face](../.claude/skills/kmplib-catalog/references/face.md) |

"O que NÃO tem":
> | Prova de vida que segure vídeo ou máscara | O `kmplib-face` só segura foto; mande o caso duvidoso para uma pessoa olhar |
> | Conferência do rosto na web | Só no app |

## Backlog
> - [ ] `kmplib-face`: licença dos pesos, conversão para iPhone, prova de igualdade e medições (`face/README.md`) antes do primeiro cliente.
