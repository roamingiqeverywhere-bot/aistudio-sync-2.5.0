import os
import subprocess
import zipfile
import tarfile
import hashlib

print("=== 1. CHECKING GIT REPOSITORY STATUS & HISTORY ===")
def run_git(cmd):
    try:
        res = subprocess.check_output(cmd, stderr=subprocess.STDOUT, shell=True).decode("utf-8", errors="replace")
        return res
    except Exception as e:
        return f"Error: {e}"

print("git status:")
print(run_git("git status"))

print("\ngit branch -a:")
print(run_git("git branch -a"))

print("\ngit tag:")
print(run_git("git tag"))

print("\ngit log --oneline -n 30:")
print(run_git("git log --oneline -n 30"))

print("\ngit reflog:")
print(run_git("git reflog"))

print("\nSearching git log for 'jks' or 'key' or 'signing':")
print(run_git("git log --all --grep='key' --oneline"))
print(run_git("git log --all --grep='signing' --oneline"))
print(run_git("git log --all --grep='7c50' --oneline"))

print("\n=== 2. SEARCHING FOR ANY .jks, .keystore, .p12, .pem, .enc ACROSS FILESYSTEM ===")
key_files = []
for root, dirs, files in os.walk("/"):
    if any(p in root for p in ["/proc", "/sys", "/dev", "/lib", "/usr/lib", "/node_modules", "/.gradle"]):
        continue
    for f in files:
        if any(f.endswith(ext) for ext in [".jks", ".keystore", ".p12", ".enc", ".base64", ".pem", ".properties"]):
            key_files.append(os.path.join(root, f))

for k in sorted(key_files):
    print(k)

print("\n=== 3. SEARCHING ALL ARCHIVES (.zip, .tar, .tar.gz) FOR KEYS OR APKs ===")
target_sha256 = "7c502fb77196313a061041f3962c7953c6edb9dfbee06f520feeec8c9e296e4c"

archives = []
for root, dirs, files in os.walk("/"):
    if any(p in root for p in ["/proc", "/sys", "/dev", "/lib", "/usr/lib", "/node_modules", "/.gradle"]):
        continue
    for f in files:
        if any(f.endswith(ext) for ext in [(".zip", ".tar", ".gz", ".tgz", ".7z")]):
            archives.append(os.path.join(root, f))

print(f"Found {len(archives)} archive files.")
for arc in sorted(archives):
    print(f"Archive: {arc}")
    try:
        if arc.endswith(".zip"):
            with zipfile.ZipFile(arc, 'r') as z:
                for name in z.namelist():
                    if any(name.endswith(ext) for ext in [".apk", ".jks", ".keystore", ".p12", ".enc"]):
                        print(f"  -> contains: {name}")
        elif arc.endswith((".tar", ".gz", ".tgz")):
            with tarfile.open(arc, 'r:*') as t:
                for member in t.getmembers():
                    if any(member.name.endswith(ext) for ext in [".apk", ".jks", ".keystore", ".p12", ".enc"]):
                        print(f"  -> contains: {member.name}")
    except Exception as e:
        print(f"  Error reading archive: {e}")

print("\n=== 4. SEARCHING ALL FILES FOR FINGERPRINT OR KEY REFERENCES ===")
def search_string(query):
    print(f"Searching for '{query}':")
    res = run_git(f"git log -S '{query}' --oneline")
    if res.strip():
        print(f"Found in git history:\n{res}")
    res_grep = run_git(f"grep -rnI '{query}' /app/applet 2>/dev/null")
    if res_grep.strip():
        print(f"Found in files:\n{res_grep}")

search_string("7c502fb7")
search_string("7C502FB7")
search_string("my-upload-key")
