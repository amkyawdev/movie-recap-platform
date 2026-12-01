Place the licensed "Anthropic Sans" font here as:

  AnthropicSans.ttf   (or .otf, or anthropic_sans.ttf / .otf)

Android does not read .woff2 — convert it first, e.g.

  pip install fonttools brotli
  python -m fontTools.ttLib.woff2 decompress AnthropicSans.woff2

The app picks the file up automatically on the next build (no code change) and
falls back to the bundled Inter (SIL OFL) when it is absent. Make sure your
licence for the font allows embedding it in the APK.
