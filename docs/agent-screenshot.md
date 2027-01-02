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
```shell
android preview list :app --all
android preview render :app --fqn=<list で得た完全修飾名>
```

- `--fqn` は必須。複数撮るときは繰り返し指定する
- 画像は一時ディレクトリに出力され、パスが標準出力に出る
- ダイアログだけの Preview は、そのままだとエラーにならず 1x1px の画像になる。Preview 関数で `Modifier.fillMaxSize()` の `Box` に入れる

### 撮影した画像をどうするか
- 撮影した画像はコミットしない
