# ai-client

Kotlin Multiplatform で作られた AI クライアントです。Android と Desktop (JVM) に対応しています。

## ホーム画面
<img src="README/home.png" height="500" />

ホームではプロジェクトを選んでチャットを開始できます。下部の入力欄からそのままメッセージや画像を送れます。

## 音声入力
サイドメニューの「音声入力」から録音し、Gemini で文字起こしできます。リアルタイム認識と一括認識を選べ、録音の聞き直し、認識結果の編集、AI による文章修正に対応しています。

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

README の画像は Paparazzi が `@Preview` を自動収集して生成します。

```sh
./gradlew :app-android:recordPaparazziDebug
```
