import subprocess
import os

apks = [
    "./public/RoamingIQ-2.2.0-RELEASE.apk",
    "./github_release/RoamingIQ-2.1.8-release.apk",
    "./apk_downloads/RoamingIQ-2.2.1-RELEASE.apk",
    "./apk_downloads/RoamingIQ-2.3.0-RELEASE.apk",
    "./apk_downloads/RoamingIQ-LATEST-RELEASE.apk",
    "./APK_DOWNLOADS/RoamingIQ-2.3.0-RELEASE.apk",
    "./APK_DOWNLOADS/RoamingIQ-LATEST-PRODUCTION.apk",
    "./APK_DOWNLOADS/RoamingIQ-LATEST-RELEASE.apk"
]

# Adjust paths to be relative to /app/applet if needed, but they seem relative to root
# If shell runs in /app/applet, then ../public/... might be needed if public is in /app
# Let's check where public is. list_dir /app showed public? No.

apksigner = "/opt/android/sdk/build-tools/36.0.0/apksigner"
target_sha256 = "7c502fb77196313a061041f3962c7953c6edb9dfbee06f520feeec8c9e296e4c"

for apk_path in apks:
    # Try both relative and absolute (relative to /app)
    # The find command earlier showed paths starting with ./ which suggests they are relative to where find was run.
    # find was run in . (which is /app/applet).
    # So ./public/... should exist if find found it.
    
    if not os.path.exists(apk_path):
        # try one level up
        alt_path = os.path.join("..", apk_path)
        if os.path.exists(alt_path):
            apk_path = alt_path
        else:
            print(f"Skipping {apk_path}: not found")
            continue
            
    try:
        output = subprocess.check_output([apksigner, "verify", "--print-certs", apk_path], stderr=subprocess.STDOUT).decode()
        print(f"--- {apk_path} ---")
        for line in output.splitlines():
            if "SHA-256 digest" in line:
                digest = line.split(":")[-1].strip()
                print(f"SHA-256: {digest}")
                if digest.lower() == target_sha256.lower():
                    print("MATCH FOUND!")
            if "certificate DN" in line:
                print(line.strip())
    except Exception as e:
        print(f"Error checking {apk_path}: {e}")
