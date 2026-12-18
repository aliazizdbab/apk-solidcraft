# APK solidcraft

Offline Android APK wrapper for [SolidCraft](https://github.com/tangency-labs/solidcraft) (open-source parametric 3D CAD in Rust), optimized for both **phones and tablets** with **built-in GitHub Releases auto-updates**.

## Features
- **100% Offline CAD Engine:** Bundles the verified SolidCraft WebAssembly release (`WebGPU` / `WebGL2`) and Arabic drawing font via `WebViewAssetLoader`.
- **In-App GitHub Auto-Updater:** Automatically checks this repository's latest Release on startup (or manually via the `Upd` button in the floating `CAD` toolbar) and installs updates in place.
- **Native Android File Import & Export:** Open and save `.scraft`, `.step`, `.stl`, `.3mf`, `.obj`, `.pdf`, `.svg`, and `.dxf` files via Android Storage Access Framework.
- **Phone & Tablet Touch Ergonomics:** Collapsible floating `CAD` toolbar (`Undo`, `Redo`, `Esc`, `Del`, `Keys`, `Rot`, `Full`, `Upd`), landscape lock toggle, and safe double-back exit.

## Download
Grab the latest signed APK from the [Releases](https://github.com/aliazizdbab/apk-solidcraft/releases/latest) page.
