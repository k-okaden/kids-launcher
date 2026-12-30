# こどもホーム

dtab d-41A をこども専用にするランチャーと、保護者用の遠隔管理画面。

- こどもモード：あそびのひろば（educational-game）だけ。動画は親が許可した時間だけボタンが出る
- 親モード：ホーム右上のすみを3秒長押し → PIN。画面を消すか30分でこどもモードに戻る
- 管理画面（`web/`）：許可・終了・ロック・時間・音量。許可した保護者の Google アカウントだけが使える

## ビルドと導入
```bash
export JAVA_HOME="$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home"
./gradlew testDebugUnitTest assembleDebug
adb install -t -r app/build/outputs/apk/debug/app-debug.apk   # 先に端末を親モードにする
adb shell dpm set-device-owner jp.kidslauncher/.Admin          # はじめの1回だけ
```

> こどもモード中は adb からも入れられない。更新するときは先に親モードにする。
> 更新には、はじめに入れたときと同じ署名鍵（ビルドしたパソコンの `~/.android/debug.keystore`）が要る。なくすと、専用化を解除して入れ直しになる。鍵はリポジトリに入れない。

## 不要アプリの整理
```bash
tools/clean-apps.sh シリアル uninstall   # 先に端末を親モードにする
tools/clean-apps.sh シリアル disable
tools/clean-apps.sh シリアル restore     # 無効にした組み込みアプリを戻す
```

## 専用化をやめる
親モードの「こども専用をやめる」。画面が使えないときは USB デバッグが ON なら
`adb shell dpm remove-active-admin jp.kidslauncher/.Admin`

## 遠隔操作（Firebase）
1. 専用の Firebase プロジェクトを作り、Authentication（匿名・Google）と Firestore を有効にする
2. `firebase.properties` に `apiKey` / `projectId` / `appId` を書く（リポジトリには入れない）
3. `tools/make-rules.sh 保護者のGmail` → `npx firebase deploy --only firestore:rules,hosting`
4. ビルドして入れ直し、管理画面で6桁の番号を見くらべて承認する

ルールのテスト：`npm run test:rules`（Java 21 以上）

設定の記録とつまずいたところ：[docs/setup-log.md](docs/setup-log.md)
