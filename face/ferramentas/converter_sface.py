#!/usr/bin/env python3
"""SFace .onnx -> .mlmodel (iPhone) e conferência de que os dois dão a mesma assinatura.

NUNCA FOI EXECUTADO: escrito a partir da documentação do onnx2torch e do coremltools. O coremltools não lê ONNX
direto (o conversor antigo está congelado), por isso o caminho passa pelo PyTorch.

    python3 -m venv venv && ./venv/bin/pip install onnx onnx2torch torch onnxruntime coremltools numpy
    ./venv/bin/python converter_sface.py converter  face_recognition_sface_2021dec.onnx sface.mlmodel
    ./venv/bin/python converter_sface.py comparar   face_recognition_sface_2021dec.onnx sface.mlmodel recortes.npy

`comparar` só roda no macOS (é o Core ML que calcula). `recortes.npy` = float32 [N, 3, 112, 112], RGB de 0 a 255, com
rostos de voluntários que autorizaram; não vai para o repositório.
"""
import hashlib
import pathlib
import sys

SHA256 = "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79"
COSSENO_MINIMO = 0.999  # estimativa do que é "a mesma assinatura"; decidir com a medição na mão


def conferir(caminho):
    if hashlib.sha256(pathlib.Path(caminho).read_bytes()).hexdigest() != SHA256:
        sys.exit("O .onnx não é o arquivo oficial (SHA-256 diferente).")


def converter(origem, destino):
    import coremltools as ct
    import numpy as np
    import torch
    from onnx2torch import convert

    conferir(origem)
    modelo = convert(origem).eval()
    exemplo = torch.zeros(1, 3, 112, 112)
    with torch.no_grad():
        tracado = torch.jit.trace(modelo, exemplo)
    # "neuralnetwork": um arquivo só, com os pesos dentro. É o que o módulo carrega da memória, sem arquivo temporário.
    ct.convert(
        tracado,
        convert_to="neuralnetwork",
        inputs=[ct.TensorType(name="rosto", shape=exemplo.shape, dtype=np.float32)],
        outputs=[ct.TensorType(name="assinatura")],
    ).save(destino)
    dados = pathlib.Path(destino).read_bytes()
    print(f'FaceModelFile(sha256 = "{hashlib.sha256(dados).hexdigest()}", sizeBytes = {len(dados)})')


def comparar(origem, destino, recortes):
    import coremltools as ct
    import numpy as np
    import onnxruntime as ort

    conferir(origem)
    onnx = ort.InferenceSession(origem, providers=["CPUExecutionProvider"])
    entrada = onnx.get_inputs()[0].name
    apple = ct.models.MLModel(destino, compute_units=ct.ComputeUnit.CPU_ONLY)
    piores = []
    for rosto in np.load(recortes).astype(np.float32):
        lote = rosto[None]
        a = onnx.run(None, {entrada: lote})[0].ravel()
        b = np.asarray(apple.predict({"rosto": lote})["assinatura"]).ravel()
        piores.append(float(a @ b / (np.linalg.norm(a) * np.linalg.norm(b))))
    if not piores:
        sys.exit("Nenhum recorte.")
    print(f"{len(piores)} rostos; menor cosseno {min(piores):.6f}")
    if min(piores) < COSSENO_MINIMO:
        sys.exit("NÃO são intercambiáveis: use outra versão do modelo no iPhone.")


if __name__ == "__main__":
    comandos = {"converter": (converter, 2), "comparar": (comparar, 3)}
    if len(sys.argv) < 2 or sys.argv[1] not in comandos or len(sys.argv) - 2 != comandos[sys.argv[1]][1]:
        sys.exit(__doc__)
    comandos[sys.argv[1]][0](*sys.argv[2:])
