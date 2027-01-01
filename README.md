# ai-client

Kotlin Multiplatform で作られた AI クライアントです。Android と Desktop (JVM) に対応しています。

## ホーム画面
<img src="README/home.png" height="500" />

ホームではプロジェクトを選んでチャットを開始できます。下部の入力欄からそのままメッセージや画像を送れます。

## 音声入力
ホームのプロジェクト「音声入力」から録音し、Gemini で文字起こしできます。リアルタイム認識と一括認識を選べ、認識結果の編集、AI による文章修正に対応しています。音声入力は「新規」で始めた単位で保存され、サイドメニューの履歴から開き直せます。

## モジュール

- `app-android`: Android アプリ
- `app-desktop`: Desktop アプリ
- `ui`: 共有 Compose UI
- `room`: Room データベース

## ビルド

```sh
./gradlew assembleDebug
./gradlew :app-desktop:jvmJar
./gradlew ktlintCheck
```

## スクリーンショット更新

README の画像は Android CLI で `@Preview` を描画して生成します。

```sh
android preview render :app-android \
  --fqn=net.matsudamper.gptclient.ui.NewChatPreview_androidKt.HomePreview \
  --output=README/home.png
```
