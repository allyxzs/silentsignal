#!/bin/bash
# Script para empacotar o projeto SilentSignal em .zip

ZIP_NAME="silentsignal-1.0.0.zip"
ROOT="silentsignal"

rm -f "$ZIP_NAME"
zip -r "$ZIP_NAME" "$ROOT" -x "*.git*" -x "*/target/*" -x "*/build/*" -x "*.iml" -x "*/out/*" -x "*/bin/*" -x "*/.idea/*" -x "*.log" -x "*/gradle/*"

echo "Pacote criado: $ZIP_NAME"
ls -lh "$ZIP_NAME"