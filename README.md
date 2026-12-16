# Turbo Downloader

An IDM-style download manager for Android with multi-connection (segmented) downloading.

## Features
- 4 tabs: Link (paste links), Running, Done, Browser
- Segmented download: the file is split into up to 16 parts that download in parallel
- Pause, resume and automatic retry when the connection drops
- Built-in browser: tap a file link and the app starts the download, with the site's cookies and session
- Choose the save folder (internal storage or SD card) before each download
- Pixeldrain /u/ links are converted to direct download links
- Foreground service with notification so downloads keep running in the background
- Red and black theme, download-arrow icon
- Three-dot menu: Settings (connections, ask-folder switch) and Developer Info

## How it works
The app asks the server for the file size and whether it supports byte ranges. If it does, the file is divided into equal parts and each part downloads on its own connection. Progress of every part is saved, so resume continues from where it stopped. If the server does not support ranges, a single connection is used.

## Build
GitHub Actions builds a debug APK on every push (see .github/workflows/build.yml). Download it from the Actions tab, under Artifacts.

## Limitations
- blob: and data: links are not supported
- Video streaming sites are not supported, only direct file links
- Speed depends on the server and your network; more connections are not always faster
- No browser integration like desktop IDM, use the built-in browser or share a link to the app

## Developer
Alvi (github.com/alvi427)
