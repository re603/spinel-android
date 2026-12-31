# Spinel - YouTube Downloader for Android

A small, simple Android app for downloading YouTube videos, playlists, audio and thumbnails, on phones and tablets.
Share a link to it, pick a quality, download.

![A video ready to download with running and finished downloads, a playlist, and the settings](docs/screenshots/phone.png)

- **Best quality by default.** You get YouTube's own video and audio streams, joined without re-encoding, up to 8K.
- **Made for the Share button.** In the YouTube app or a browser, tap **Share** and choose **Spinel**.
- **Playlists.** Choose which videos you want; they are saved in order, in a folder named after the playlist.
- **Editor-friendly files.** One button gives you files that video editors open without trouble.
- **Audio only and thumbnails.** Save just the sound, or just the picture.
- **Keeps going in the background.** Downloads continue, with a progress notification, while you use other apps.
- **Light and dark.** Follows the device, or choose one yourself.

There is also a [Windows version](https://github.com/re603/spinel-windows).

## Install

1. Open the [latest release](https://github.com/re603/spinel-android/releases/latest) and download the file ending in `arm64-v8a.apk`. Almost every phone and tablet needs that one.
2. Open the downloaded file. Android asks once whether your browser or file manager may install apps; allow it.
3. Start **Spinel** from the app list.

Android 10 or newer is required. The other two files in a release are for unusual devices: `armeabi-v7a` for old 32-bit phones, `x86_64` for Chromebooks and emulators.

The app is not on Google Play, so Play Protect may say it does not recognise it. Choose **Install anyway**.

The first start takes a few seconds: the app unpacks the tools it works with ([yt-dlp](https://github.com/yt-dlp/yt-dlp), [ffmpeg](https://ffmpeg.org/) and [QuickJS](https://bellard.org/quickjs/)) and fetches the current yt-dlp, which it keeps up to date from then on.

## Download a video

Tap **Share** on a video in the YouTube app and choose **Spinel**, or copy a link and tap **Paste** in the app. Ordinary videos, Shorts and `youtu.be` links all work.

The app shows the video and selects the highest quality. Tap the quality to choose another one, then tap **Download**. The line next to the quality tells you what you will get: the format and the file size.

Downloads appear in a list (beside the video on a tablet, underneath it on a phone), and you can add more while they run. When one is finished you can play it, share it or show it in its folder.

![On a tablet the video is on the left and the downloads are on the right](docs/screenshots/tablet.png)

Files are saved in **Download/Spinel** on the device, where the Files app, the gallery and every other app can find them. The app needs no storage permission for this.

## Download a playlist

Share or paste a playlist link and the app lists every video in it. All of them are selected to begin with; untick the ones you do not want and tap **Download**. The quality starts at **Best**; you can pick a lower one for the whole list.

<img src="docs/screenshots/playlist.png" alt="A playlist with its videos listed and selected, in the dark and the light look" width="640">

The videos are saved in a folder named after the playlist and numbered in playlist order. A video that does not exist in the quality you picked is saved in the closest quality it has.

## Files for video editing

YouTube's best-quality streams use newer formats (AV1, VP9, Opus) that many video editors refuse to open. Turn on **Editor-friendly** before downloading and the app makes a file that editors import directly.

- **1080p and below:** the app takes YouTube's own editor-ready version (H.264 video with AAC audio). Nothing is converted.
- **Above 1080p:** YouTube has no such version, so the app downloads the best one and converts it on the device. This takes a while and uses battery; the picture stays visually the same.

Leave it off when you only want to watch: you get the best quality in a smaller file. The **?** next to the button shows this explanation in the app.

<img src="docs/screenshots/editor-friendly.png" alt="A video with Editor-friendly turned on, and the explanation the app gives" width="640">

## Audio only and thumbnails

- **Audio only** saves just the sound. By default this is YouTube's original audio, untouched. MP3 and WAV can be chosen in settings.
- **Save only the thumbnail** saves the video's picture as a JPG without downloading the video. In a playlist it does the same for every selected video.

## Settings

The button at the top right opens the settings.

<img src="docs/screenshots/settings.png" alt="The settings, from top to bottom" width="640">

| Setting | What it does |
| --- | --- |
| Appearance | Automatic (follows the device), light or dark. |
| Quality offered first | Start each new link at the highest quality, or at the one you used last time. |
| HDR | Off by default, because HDR looks washed out on screens that do not support it. |
| Audio only saves as | Original (best quality), MP3 or WAV. |
| Editor-friendly video saves as | H.264, which suits almost everything, or ProRes, which makes very large files. |
| Downloads are saved in | Shows the folder and opens it. |
| YouTube account | Sign in or out (see below). |
| About | Shows the versions of the tools and checks for updates. |

## Signing in to YouTube

You do not need an account for most videos. YouTube asks for one in a few cases, such as age-restricted or members-only videos, or when it wants to confirm you are not a bot. The app then shows a **Sign in to YouTube** button, and the video loads by itself once you are signed in.

<img src="docs/screenshots/sign-in.png" alt="A video that YouTube wants a sign-in for, with the Sign in to YouTube button" width="300">

Signing in happens on Google's own page; the app never sees your password. It keeps only the resulting session, encrypted, on your device. **Sign out** in settings deletes it.

Downloading a lot while signed in can get an account flagged by YouTube. If you download often, a second account is the safer choice.

## Uninstall

Remove the app like any other: hold its icon and choose **Uninstall**. That deletes the app's tools, your settings and the saved sign-in. Your downloaded files in **Download/Spinel** are never touched.

## License

Spinel YouTube Downloader is open source under the [GPL-3.0 license](LICENSE). You are free to use, change and share it, as long as what you share stays open under the same license.
