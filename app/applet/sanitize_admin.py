path = "app/src/main/java/com/example/ui/screens/AdminPortalScreen.kt"
with open(path, "r") as f:
    code = f.read()

# Find where Tab 3 ends: after items(RoamingRepository.auditLogs) { ... } } }
marker = "items(RoamingRepository.auditLogs) {"
pos = code.find(marker)
if pos != -1:
    # find the end of tab 3 block (after audit logs card and closing braces)
    # let us locate "// ADMIN CREATE PROPERTY MODAL"
    modal_pos = code.find("// ADMIN CREATE PROPERTY MODAL")
    if modal_pos != -1:
        tab3_end_pos = code.rfind("}", 0, modal_pos)
        # We want: Tab 3 ends, then Tab 4 starts, then LazyColumn closes, then Scaffold closes, then AdminPortalScreen closes, then ADMIN CREATE PROPERTY MODAL.
        
        tab4_block = """
        4 -> { // TAB 4: PACKAGES & CATEGORIES MANAGEMENT
          item {
            Text("Admin Package Categories & Experiences", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
          }
          items(RoamingRepository.packageCategories, key = { it.id }) { cat ->
            Card(
              shape = RoundedCornerShape(12.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              modifier = Modifier.fillMaxWidth()
            ) {
              Row(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(cat.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                  Text(cat.description, fontSize = 11.sp, color = TextSecondary)
                  Text("Status: " + if (cat.isPublished) "PUBLISHED" else "UNPUBLISHED", fontSize = 10.sp, color = PrimaryTeal)
                }
                Switch(
                  checked = cat.isPublished,
                  onCheckedChange = { checked ->
                    cat.isPublished = checked
                    RoamingRepository.updatePackageCategory(cat)
                  }
                )
              }
            }
          }
          item {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Published Travel Packages", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
          }
          items(RoamingRepository.packages, key = { it.id }) { pkg ->
            Card(
              shape = RoundedCornerShape(12.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              modifier = Modifier.fillMaxWidth()
            ) {
              Row(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(pkg.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                  Text(pkg.destination + " • ₹" + pkg.priceInr + " • " + pkg.durationDays + " Days", fontSize = 11.sp, color = TextSecondary)
                }
                Button(
                  onClick = {
                    RoamingRepository.deletePackage(pkg.id)
                    Toast.makeText(context, "Package archived safely!", Toast.LENGTH_SHORT).show()
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = StatusRed.copy(alpha = 0.2f))
                ) {
                  Text("Archive", color = StatusRed, fontSize = 11.sp)
                }
              }
            }
          }
        }
"""
        # Reconstruct clean ending: up to end of Tab 3, add Tab4, then close when, LazyColumn, Scaffold, Function, Modal.
        # Let us find where Tab 3 ends precisely.
        audit_end = code.find("Text(\"Actor: \\${log.actorId}\")", pos)
        if audit_end != -1:
            end_of_tab3 = code.find("}", audit_end)
            end_of_when = code.find("}", end_of_tab3)
            
            new_body = code[:end_of_when] + tab4_block + "\n      }\n    }  }\n\n  " + code[modal_pos:]
            with open(path, "w") as f:
                f.write(new_body)
            print("Sanitized AdminPortalScreen.kt successfully")

print("Sanitization script completed")
