"""Monta o texto da Release: cabeçalho + seção da versão atual + versões anteriores (RELEASE_NOTES.md)."""
import re
import sys

HEADER = """# Zero Player

Versão Android do Zero Player (baseado no [YumaPlayer](https://github.com/MuwMx/YumaPlayer), GPL-3.0), assinada com a chave própria do projeto.

**Qual APK baixar**
- `app-gms-mobile-arm64-release.apk`: recomendado para celulares atuais.
- `app-gms-mobile-universal-release.apk`: funciona em qualquer celular (arquivo maior).
- `app-foss-*`: variante sem serviços do Google (sem Chromecast).
"""

# Versões anteriores mostradas abaixo da atual (o GitHub limita o tamanho do texto).
PREVIOUS = 8


def main(version: str, path: str) -> None:
    sys.stdout.reconfigure(encoding="utf-8")
    text = open(path, encoding="utf-8").read()
    sections = re.split(r"^## ", text, flags=re.MULTILINE)[1:]
    parsed = [(s.split("\n", 1)[0].strip(), s.split("\n", 1)[1].strip() if "\n" in s else "") for s in sections]
    index = next(i for i, (v, _) in enumerate(parsed) if v == version)
    out = [HEADER, f"**Novidades desta versão ({version})**", parsed[index][1], ""]
    for v, body in parsed[index + 1 : index + 1 + PREVIOUS]:
        out += [f"**Da versão {v}**", body, ""]
    print("\n".join(out).rstrip() + "\n")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
