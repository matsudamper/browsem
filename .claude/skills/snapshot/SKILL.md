---
name: snapshot
description: UI コンポーネントの実装・変更（@Preview の追加・修正を含む）が完了したタイミングで Android CLI でスクリーンショットを撮影します。
context: fork
agent: general-purpose
argument-hint: "[フィルター文字列]"
---

## 手順

1. `android preview list :app --all` で Preview の完全修飾名を列挙する。
2. `$ARGUMENTS` が指定されていれば、完全修飾名から該当する Preview を選ぶ。指定されていなければ全件を対象とする。
3. `android preview render :app --fqn=<完全修飾名>` で撮影する。複数件は `--fqn` を繰り返し指定する。
4. 撮影した画像を開いて確認し、画像のパスを返す。失敗した場合は理由を返す。
