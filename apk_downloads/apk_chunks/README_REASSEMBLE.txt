RoamingIQ 2.5.0 — Non-Destructive APK Reassembly & Verification Instructions
=============================================================================

These two chunks are an exact, unmodified byte split of:
  release_dist/RoamingIQ-2.5.0-FRESH-START-DEBUG.apk (36,459,331 bytes / 34.77 MiB)

Chunk Files (each strictly < 20 MiB):
  1. RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part00  (18,874,368 bytes / 18.00 MiB)
     SHA-256: 87487ef9cd5ee52d89ea66acc011717493654b08a7e3841342c438dc0b1b032e
  2. RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part01  (17,584,963 bytes / 16.77 MiB)
     SHA-256: c3fe405083fd7303d00ea5ddfe651967c1388bd0a19398baeac17c333ca2882d

Expected Reassembled Full APK:
  File:    RoamingIQ-2.5.0-FRESH-START-DEBUG.apk
  Size:    36,459,331 bytes
  SHA-256: 4c69f034ac34076cde66656fe35626acfb42b811a552e742575c99da6b54e5a5

--- macOS / Linux ---
1. Verify chunks:
   sha256sum -c CHUNK_SHA256SUMS.txt
2. Reassemble exact APK:
   cat RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part00 RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part01 > RoamingIQ-2.5.0-FRESH-START-DEBUG.apk
3. Verify reassembled APK SHA-256:
   sha256sum RoamingIQ-2.5.0-FRESH-START-DEBUG.apk
   # Must equal: 4c69f034ac34076cde66656fe35626acfb42b811a552e742575c99da6b54e5a5

--- Windows (Command Prompt) ---
1. Reassemble exact APK:
   copy /b RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part00+RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part01 RoamingIQ-2.5.0-FRESH-START-DEBUG.apk
2. Verify reassembled APK SHA-256:
   certutil -hashfile RoamingIQ-2.5.0-FRESH-START-DEBUG.apk SHA256
   REM Must equal: 4c69f034ac34076cde66656fe35626acfb42b811a552e742575c99da6b54e5a5

--- Windows (PowerShell) ---
1. Reassemble exact APK:
   $p0 = [IO.File]::ReadAllBytes("RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part00")
   $p1 = [IO.File]::ReadAllBytes("RoamingIQ-2.5.0-FRESH-START-DEBUG.apk.part01")
   $out = [IO.File]::OpenWrite("RoamingIQ-2.5.0-FRESH-START-DEBUG.apk")
   $out.Write($p0, 0, $p0.Length); $out.Write($p1, 0, $p1.Length); $out.Close()
2. Verify reassembled APK SHA-256:
   (Get-FileHash RoamingIQ-2.5.0-FRESH-START-DEBUG.apk -Algorithm SHA256).Hash.ToLower()
   # Must equal: 4c69f034ac34076cde66656fe35626acfb42b811a552e742575c99da6b54e5a5
