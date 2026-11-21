path = "app/src/main/java/com/example/ui/screens/AdminPortalScreen.kt"
with open(path, "r") as f:
    code = f.read()

# remove any trailing 4 -> block if present
if "4 -> {" in code:
    idx = code.find("4 -> {")
    # find the matching closing brace or clean up before admin modal
    modal_idx = code.find("// ADMIN CREATE PROPERTY MODAL")
    if modal_idx != -1:
        code = code[:idx] + "\n      }\n    }  }\n\n  " + code[modal_idx:]

with open(path, "w") as f:
    f.write(code)
print("Cleaned up AdminPortalScreen.kt")
