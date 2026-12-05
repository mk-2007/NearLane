# NearLane delivery plan

Android and PC-to-PC transfers are both release targets. Windows 11 is the first desktop target. Android-to-PC interoperability requires a shared protocol and separate acceptance tests.

## Current implementation

The android directory contains the recovered Android prototype. Its README records earlier JVM smoke tests and identifies unfinished platform adapters. The Windows prototype in desktop streams one file over a direct TCP connection secured by TLS 1.3. It uses an ephemeral pinned certificate and a single-use invitation. Both operators approve the transfer. A receiver chooses the output path and the sender receives confirmation only after digest verification and publication. These prototypes currently use different protocols.

## Run a Windows development transfer

From the project root, run `pwsh -File .\desktop\Start-Instant.ps1` on each PC to use the file picker. The commands below also work when you want to supply paths directly.

Use two Windows 11 PCs with PowerShell 7.4 or newer on the same trusted LAN. Ethernet is suitable for throughput testing. Pick a receiving folder with enough free disk space. On the receiver, substitute its actual LAN IPv4 address and a new output filename.

~~~powershell
pwsh -File .\desktop\Instant.ps1 -ListenAddress 192.168.1.20 -SaveAs 'D:\Transfers\lecture.mp4'
~~~

Share the printed invitation privately. On the sender run the following and paste the invitation at the prompt.

~~~powershell
pwsh -File .\desktop\Instant.ps1 -File 'D:\Videos\lecture.mp4'
~~~

Confirm the displayed file and endpoint on both PCs. The temporary listener uses a dynamic port, so local firewall and Wi-Fi client isolation can affect reachability. After interruption, start a fresh invitation. An abrupt process exit may leave a .partial file beside the destination.

## Milestones and acceptance

1. Establish a runnable baseline. Build the restored Android project with an Android SDK. Run the desktop loopback check from the project root with Node and PowerShell using `node desktop/smoke.mjs`. Repeat on two physical Windows machines and verify decline, interrupted write, occupied destination and empty file behavior.
2. Measure desktop speed. Transfer a 10 GB file over gigabit Ethernet and local Wi-Fi. Record verified bytes, wall time, effective MB/s, link speed, disk speed and peak memory. Compare to a baseline file copy on the same equipment. Target the PRD's 30 MB/s where the link and disks allow it.
3. Unify pairing and transfer. Select a reviewed transport design for Android and Windows. Define shared invitation, manifest and framing test vectors. Add matching safety codes, bilateral consent, authenticated chunk checkpoints, expiry and a 24-hour resume window. Verify Android-to-Android and Windows-to-Windows before attempting cross-platform transfers.
4. Finish the user experience. Add the Windows file and folder picker, incoming manifest preview, transfer controls and receipts. Wire Android Wi-Fi Direct, QR pairing, storage selection and foreground progress to real transfers.
5. Qualify the release. Exercise large files, folder batches, interrupted sessions, low disk space and cleanup across real devices. Complete the independent assessment required by the PRD, sign the installers and Android bundle, and pilot the release before public distribution.
