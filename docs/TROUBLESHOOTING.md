# Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| Dashboard says recording is unavailable | The ffmpeg engine could not load (Gradle sync did not fetch FFmpegKit, or an ABI is missing). See BUILD_AND_SETUP section 2 and Diagnostics. |
| Telegram says not installed | The TDLib library did not load. See BUILD_AND_SETUP section 3 and Diagnostics. |
| Camera test: "did not answer in time" | The camera may only offer `rtsps://`. Turn on Secure connection (RTSPS) in Edit camera and test again. |
| Camera test: secure connection failed | Wrong port, or the camera does not use TLS on that port. Use the address the camera shows. |
| Test passes for an RTSPS camera but recording fails | The ffmpeg build has no TLS support. See BUILD_AND_SETUP section 2. |
| Live preview says it is not available | Preview does not support rtsps:// yet. Recording works. |
| Bot test fails | Settings, Backup bot lists the exact problem: bot not in a group, not admin on the backup group, no Manage topics right, or the group is not a forum. |
| Camera test: authentication failed | Wrong user or password. Some cameras need a separate stream account. |
| Camera test: path not found | Wrong stream path. Check the camera manual, try `/stream1`, `/live`, `/h264`. |
| Camera test passes but recording keeps reconnecting | The camera allows few viewers. Close the live preview and other viewers. Try TCP. |
| Recording stops after a while | Phone maker battery limits. See Setup, then reboot-test. |
| Uploads wait | Check the banner on the Queue screen: network, Wi-Fi only, charging only, battery, heat, login, or no group chosen. |
| Same group chosen twice | Primary and backup must differ. Fix in Groups. |
| Storage not available | SD card missing and internal fallback is off. Insert it or enable fallback. |
| Storage full, nothing deleted | Only files that are verified in both groups and not kept are ever removed. Fix uploads, add storage, or lower bitrate. |
| Gallery item says it is only in Telegram | The local copy was cleaned up after a verified backup. Open it to download. |
| Restore found nothing | Log in with the same account and choose the same groups first. |
| Recorder is silent alert | The recorder is off, offline, crashed or its Telegram login expired. |

Run Diagnostics for battery, thermal state, network, free storage and the capacity planner.


## Telegram asks me to log in again
1. Open Telegram on your phone, Settings, Devices. If BondCam is missing there, Telegram ended the session (not the app). BondCam now
   shows this in the Events list and on the login screen with the reason Telegram gave.
2. Common server-side causes: the session was terminated from another device or by "Terminate all other sessions"; you pasted or
   forwarded the login code inside Telegram (Telegram cancels logins whose code was shared); the account got a new api_id/api_hash
   restriction; using the same api_id from many places.
3. If BondCam is listed in Devices but the app shows the login form, update to this version and see Diagnostics. A connecting message
   ("Telegram is connecting with the saved login") is not a logout.
4. Installing a build with a different package name (debug builds end in .debug) or a different signing key is a different app with its
   own empty login. Keep using the same variant, or log in once in each.
