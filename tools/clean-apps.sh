#!/bin/bash
# 使い方: tools/clean-apps.sh 端末のシリアル disable|uninstall|restore
#   disable   … 組み込みアプリを無効にする（restore で戻せる）
#   uninstall … あとから入れられたアプリを削除する（端末を親モードにしてから）
set -u
S=${1:?シリアルを指定}; MODE=${2:?disable / uninstall / restore}
D="com.nttdocomo.android"
UNINSTALL="$D.photocollection $D.mydocomo $D.dpoint $D.cloudstorageservice $D.anshinsecurity
com.rsupport.rs.activity.ntt jp.dmapnavi.navi02 jp.co.lawson.android com.amazon.kindle jp.co.sharp.android.parents.kidsguard jp.co.nttdocomo.contentsheadline"
DISABLE="$D.dmenu2 $D.store $D.mymagazine $D.mascot $D.sha2.kids $D.schedulememo $D.databackup $D.msg $D.cloudset
$D.sdcardbackup $D.devicehelp jp.co.nttdocomo.carriermail jp.co.nttdocomo.anshinmode jp.co.omronsoft.android.decoemojimanager_docomo
com.google.android.apps.docs com.google.android.apps.docs.editors.docs com.google.android.apps.docs.editors.sheets
com.google.android.apps.docs.editors.slides com.google.android.apps.googleassistant com.google.android.apps.magazines
com.google.android.apps.maps com.google.android.apps.podcasts com.google.android.apps.subscriptions.red
com.google.android.apps.tachyon com.google.android.apps.walletnfcrel com.google.android.apps.youtube.music
com.google.android.calendar com.google.android.gm com.google.android.videos com.google.ar.lens"
run() { printf '%-55s ' "$2"; adb -s "$S" shell $1 "$2" </dev/null 2>&1 | grep -v '^\s*at ' | head -1; }
has() { adb -s "$S" shell pm list packages </dev/null | tr -d '\r' | grep -qx "package:$1"; }
case $MODE in
  disable)   for p in $DISABLE;   do has "$p" && run "pm disable-user --user 0" "$p"; done ;;
  restore)   for p in $DISABLE;   do has "$p" && run "pm enable --user 0" "$p"; done ;;
  uninstall) for p in $UNINSTALL; do has "$p" && run "pm uninstall --user 0" "$p"; done ;;
  *) echo "disable / uninstall / restore のどれか" >&2; exit 1 ;;
esac
