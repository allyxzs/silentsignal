#!/bin/bash
# Empacota o projeto SilentSignal em .zip (a partir da raiz do repositório).
set -euo pipefail
cd "$(dirname "$0")"
ZIP_NAME="silentsignal-2.0.0.zip"
rm -f "$ZIP_NAME"
zip -r "$ZIP_NAME" . \
  -x ".git/*" -x "*/target/*" -x "*/build/*" -x "*.iml" -x "*/out/*" \
  -x "*/bin/*" -x "*/.idea/*" -x "*.log" -x ".gradle/*" -x "$ZIP_NAME"
echo "Pacote criado: $ZIP_NAME"
ls -lh "$ZIP_NAME"
