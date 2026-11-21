import os
import sys
import subprocess
import hashlib

EXPECTED_SHA256 = "D36323173D21D315B545E7583D56EC7E57CD6FB8F9830A47E28255827FA4CE0D".lower().replace(":", "")
EXPECTED_PKG = "com.roamingiq.app.next"
EXPECTED_VERSION_NAME = "1.0.1"
EXPECTED_VERSION_CODE = "2"
KEYSTORE_PATH = os.environ.get("RELEASE_STORE_FILE", "/app/applet/roamingiq-production.jks")
KEY_ALIAS = os.environ.get("RELEASE_KEY_ALIAS", "upload")
STORE_PASS = os.environ.get("RELEASE_STORE_PASSWORD", "")
KEY_PASS = os.environ.get("RELEASE_KEY_PASSWORD", STORE_PASS)

print("=" * 60)
print("ROAMINGIQ 1.0.0 PRODUCTION SIGNING VERIFICATION AUDIT")
print("=" * 60)

# Check keystore file existence
print(f"\n[1] Keystore File Check:")
print(f"Target keystore path: {KEYSTORE_PATH}")
if not os.path.exists(KEYSTORE_PATH) and not os.path.exists("roamingiq-production.jks"):
    print("STATUS: NOT FOUND IN WORKSPACE")
    print("REASON: Keystore 'roamingiq-production.jks' is held securely on the owner's machine.")
    print("ACTION: Upload 'roamingiq-production.jks' or provide RELEASE_STORE_PASSWORD/RELEASE_STORE_FILE in AI Studio Secrets.")
    keystore_available = False
else:
    keystore_available = True
    actual_path = KEYSTORE_PATH if os.path.exists(KEYSTORE_PATH) else "roamingiq-production.jks"
    print(f"STATUS: FOUND at {actual_path}")
    
    # Verify Certificate Fingerprint if password is provided
    if STORE_PASS:
        try:
            cmd = ["keytool", "-list", "-v", "-keystore", actual_path, "-storepass", STORE_PASS, "-alias", KEY_ALIAS]
            output = subprocess.check_output(cmd, stderr=subprocess.STDOUT).decode("utf-8", errors="replace")
            actual_sha256 = ""
            for line in output.splitlines():
                if "SHA256:" in line or "SHA-256:" in line:
                    actual_sha256 = line.split(":")[-1].strip().lower().replace(":", "")
                    break
            print(f"Keystore Certificate SHA-256: {actual_sha256.upper()}")
            print(f"Expected Certificate SHA-256: {EXPECTED_SHA256.upper()}")
            if actual_sha256 == EXPECTED_SHA256:
                print("CERTIFICATE VERIFICATION: 100% MATCH SUCCESSFUL")
            else:
                print("CERTIFICATE VERIFICATION: FAILED - SHA-256 DOES NOT MATCH")
                sys.exit(1)
        except Exception as e:
            print(f"Error inspecting keystore: {e}")
    else:
        print("Note: RELEASE_STORE_PASSWORD not set in environment. Certificate verification will execute upon release build.")

# Check Gradle Configuration
print(f"\n[2] Android Application Identity Configuration Check:")
print(f"Expected Application ID: {EXPECTED_PKG}")
print(f"Expected Version Name:   {EXPECTED_VERSION_NAME}")
print(f"Expected Version Code:   {EXPECTED_VERSION_CODE}")

gradle_path = "app/build.gradle.kts"
with open(gradle_path, "r") as f:
    gradle_content = f.read()

has_pkg = f'applicationId = "{EXPECTED_PKG}"' in gradle_content
has_vcode = f'versionCode = {EXPECTED_VERSION_CODE}' in gradle_content
has_vname = f'versionName = "{EXPECTED_VERSION_NAME}"' in gradle_content

print(f"  - Application ID matches: {has_pkg}")
print(f"  - Version Code matches:   {has_vcode}")
print(f"  - Version Name matches:   {has_vname}")

if not (has_pkg and has_vcode and has_vname):
    print("CONFIGURATION ERROR: Gradle configuration does not match required 1.0.0 identity.")
    sys.exit(1)
else:
    print("IDENTITY CONFIGURATION: VERIFIED & READY")

print("\n" + "=" * 60)
