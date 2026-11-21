import os
import subprocess
import hashlib

ORIGINAL_SHA256 = "7c502fb77196313a061041f3962c7953c6edb9dfbee06f520feeec8c9e296e4c"
REPLACEMENT_SHA256 = "f7d967ca2b1f3b91fd9f889652c2532f45964cfc0bd1996dcfd81097c36e3747"

def verify_all_apks():
    all_apks = subprocess.check_output(["find", ".", "-name", "*.apk"]).decode().splitlines()
    results = []
    for apk in all_apks:
        try:
            output = subprocess.check_output(
                ["/opt/android/sdk/build-tools/36.0.0/apksigner", "verify", "--print-certs", apk],
                stderr=subprocess.STDOUT
            ).decode()
            
            fingerprint = None
            for line in output.splitlines():
                if "SHA-256 digest:" in line:
                    fingerprint = line.split(":")[-1].strip().lower()
                    break
            
            if fingerprint:
                results.append((apk, fingerprint))
        except:
            continue
    return results

print(f"Investigating original fingerprint: {ORIGINAL_SHA256}\n")
all_results = verify_all_apks()

found_original = False
for apk, fp in all_results:
    if fp == ORIGINAL_SHA256:
        print(f"MATCH FOUND: {apk}")
        found_original = True
    elif fp == REPLACEMENT_SHA256:
        print(f"Replacement Key Found (F7D9): {apk}")

if not found_original:
    print("\nNo direct match for the original fingerprint found among local APK files.")
    print("Checking for keystore files and backups...")
    
    potential_keys = subprocess.check_output(
        ["find", ".", "-name", "*.jks", "-o", "-name", "*.keystore", "-o", "-name", "*.enc", "-o", "-name", "*.base64"]
    ).decode().splitlines()
    
    for key_file in potential_keys:
        print(f"Candidate key file: {key_file}")

print("\nInvestigation complete.")
