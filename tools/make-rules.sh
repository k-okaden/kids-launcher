#!/bin/bash
# 使い方: tools/make-rules.sh 保護者のGmail [もう1人のGmail ...]
set -euo pipefail
cd "$(dirname "$0")/.."
[ $# -ge 1 ] || { echo "保護者のメールアドレスを指定してください" >&2; exit 1; }
list=""
for m in "$@"; do
  [[ "$m" =~ ^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+$ ]] || { echo "形式が違います: $m" >&2; exit 1; }
  list+="${list:+, }'$m'"
done
sed "s/\[__PARENT_EMAILS__\]/[$list]/" firestore.rules.template > firestore.rules
echo "firestore.rules を作りました"
