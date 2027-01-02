# スクリーンショット

## 共通ルール

### UI 変更時
以下の手順は、UI を変更する作業セッション内でのみ適用する。

- `@Preview` を追加/更新し、Android CLI の `android preview` で変更に関係する Preview を撮影する
- 撮影した画像を開いて、崩れや描画の失敗がないか確認する
- 撮影結果はセッションのチャットに貼る
- 撮影できないときは、できなかった理由をチャットで伝える

## リポジトリ固有ルール

### 撮影
Preview は KMP ライブラリの `:ui` にあるが、`android preview` は `com.android.application` と `com.android.library` のモジュールしか受け付けない。
`:ui` は直接指定せず、依存元の `:app-android` を指定する。

```shell
android preview list :app-android --all
android preview render :app-android --fqn=<list で得た完全修飾名>
```

- `--fqn` は必須。複数撮るときは繰り返し指定する
- 画像は一時ディレクトリに出力され、パスが標準出力に出る
- 画像の大きさは Preview によって異なる。`device` を指定していなければ、画面全体に広がるものは 1080x2340px、それ以外は内容に合わせた大きさになる
- ダイアログだけの Preview は、そのままだとエラーにならず 1x1px の画像になる。Preview 関数で `Modifier.fillMaxSize()` の `Box` に入れる
- 1 件でも描画に失敗すると終了コードが 1 になる。成功した分の画像は出力される

### 撮影した画像をどうするか
- README から参照されている `README/` の画像は、表示内容が変わったら撮り直した画像で上書きしてコミットする
- それ以外の画像はコミットしない
- `README/home.png` は `HomePreview` を撮影したもの
