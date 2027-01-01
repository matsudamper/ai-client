# スクリーンショット

## 共通ルール

### UI 変更時
以下の手順は、UI を変更する作業セッション内でのみ適用する。

- `@Preview` を追加/更新し、Android CLI の `android preview` で変更に関係する Preview を撮影する
- 撮影した画像を開いて、崩れや描画の失敗がないか確認する
- 撮影結果はセッションのチャットに貼る
- Android CLI で撮影できないときは Paparazzi で撮影し、できなかった理由をチャットで伝える

## リポジトリ固有ルール

### 使い分け
- UI 変更時の確認: Android CLI
- ダイアログだけの Preview の確認: Paparazzi。Android CLI ではエラーにならず 1x1px の画像になるため
- README に載せる画像の更新: Paparazzi。端末サイズをテスト側で固定していて、画像の大きさが揃うため

### Android CLI での撮影
Preview は KMP ライブラリの `:ui` にあるが、`android preview` は `com.android.application` と `com.android.library` のモジュールしか受け付けない。
`:ui` は直接指定せず、依存元の `:app-android` を指定する。

```shell
android preview list :app-android --all
android preview render :app-android --fqn=<list で得た完全修飾名>
```

- `--fqn` は必須。複数撮るときは繰り返し指定する
- 画像は一時ディレクトリに出力され、パスが標準出力に出る。コミットしない
- 画像の大きさは Preview によって異なる。`device` を指定していなければ、画面全体に広がるものは 1080x2340px、それ以外は内容に合わせた大きさになる
- 1 件でも描画に失敗すると終了コードが 1 になる。成功した分の画像は出力される

### Paparazzi での撮影
```shell
./gradlew :app-android:recordPaparazziDebug
```

### Paparazzi で撮影した画像をどうするか
基準は README から参照されているかどうかで、リポジトリにコミット済みかどうかではない。

- README から参照されている画像は、撮り直した結果で更新してコミットする
- それ以外の画像はコミットしない

置き場所で基準を担保している。

- `app-android/src/test/snapshots/` は Paparazzi の出力先で、`.gitignore` 済み。ここは触らない
- `README/` は README が参照する画像の置き場で、追跡対象。撮影結果をここへコピーして更新する

出力先が丸ごと `.gitignore` 済みなので、撮影しただけでは差分は出ない。
差分が出ない状態を「更新不要」と解釈しない。README/ へのコピーは自分で行う。

### プレビュー名を変えたとき
Paparazzi の出力ファイル名はプレビュー関数名から作られるため、関数名を変えると
出力ファイル名も変わる。README が参照している画像が古い名前の出力から来ている場合は、
新しい名前の出力からコピーし直して README 側を実態に追従させる。
