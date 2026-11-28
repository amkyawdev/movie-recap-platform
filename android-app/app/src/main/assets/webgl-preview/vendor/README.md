# Vendored libraries

The WebView is configured offline, so no CDNs are fetched at render time.

Place a local, MIT-licensed UMD build of Three.js here as `three.min.js`:

```
curl -L -o three.min.js https://unpkg.com/three@0.160.0/build/three.min.js
```

Alternatively vendor `https://cdn.jsdelivr.net/npm/three@0.160.0/build/three.min.js`.
Keep the version pinned in `index.html`.