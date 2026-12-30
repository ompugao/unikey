# Unikey

低認知負荷の「不変フレーム（Invariant Shell）」UI と、[`azooKey/Zenzai`](https://github.com/azooKey/AzooKeyKanaKanjiConverter) オンデバイス・ニューラルかな漢字変換を備えた Android IME（Kotlin + Jetpack Compose）。

## 主な特徴

- **不変フレーム UI（全 5 モードで機能キー・切替タブの座標固定）**
  - 最下段ドックに `[かな] [英字] [123] [記号] [☺] [空白/変換] [改行/確定]` を固定配置（手動切替のみ）
  - 右上に削除キー `⌫`（長押し連続削除・左スワイプ一括クリア）を全モード共通座標で固定
  - 上部に 10 キー固定のクイック記号バー（英字モード時のみ `、。？！` → `, . ? !` 連動、`「」`/`()` ペア入力＋カーソル中央配置）
  - 空白キーの左右スワイプによるカーソル移動
- **オンデバイス Zenzai かな漢字変換**
  - `azooKey/llama.cpp`（`feat/zenz-hc4-gguf`）を Android NDK（`arm64-v8a` / `x86_64`）でビルドし JNI 統合
  - アプリ内設定から `Miwa-Keita/zenz-v3.5-xsmall-gguf`（約 58MB）を取得またはローカル `.gguf` を読み込み可能（未取得時は内蔵軽量辞書で動作）
- **Bitwarden / Android Inline Autofill 対応**
  - Android 11+ 標準の Inline Autofill Suggestions API に対応し、候補バー中央へ認証候補チップを表示
  - パスワード欄・シークレット欄での変換／学習抑止
- **絵文字モード・書記素削除・4 段階バイブ**
  - 履歴保存付き 5 カテゴリ絵文字グリッド、サロゲートペア・ZWJ 結合文字の 1 文字削除、4 段階（オフ/弱/中/強）触覚フィードバック

## モジュール構成

- `:converter` — Pure Kotlin（フリック入力、書記素クラスタ計算、Zenzai プロンプト構築、軽量辞書＋ハイブリッド変換パイプライン）
- `:zenz` — Android Native / JNI（`zenz_bridge.cpp` + `azooKey/llama.cpp` 共有ライブラリ）
- `:app` — Android `InputMethodService`、Jetpack Compose キーボード UI、設定＆モデル管理画面

## ビルド手順

前提：JDK 21 / Android SDK (API 35) / Android NDK (`29.0.14206865`) / CMake / Ninja

```bash
# 1. azooKey/llama.cpp を arm64-v8a / x86_64 向けにビルド
./scripts/build_llama_android.sh

# 2. 単体テストとデバッグ APK のビルド
./gradlew :converter:test :app:testDebugUnitTest :app:assembleDebug
```

ビルド成果物：`app/build/outputs/apk/debug/app-debug.apk`
