path = "app/src/main/java/com/example/ui/screens/AdminPortalScreen.kt"
with open(path, "r") as f:
    code = f.read()

target_tabs = 'val tabs = listOf("Operators", "Properties", "Bookings", "Settings & Audit")'
replacement_tabs = 'val tabs = listOf("Operators", "Properties", "Bookings", "Settings & Audit", "Packages & Categories")'

if target_tabs in code:
    code = code.replace(target_tabs, replacement_tabs, 1)

tab4_content = """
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

if "4 -> {" not in code:
    last_brace_idx = code.rfind("}")
    if last_brace_idx != -1:
        code = code[:last_brace_idx] + tab4_content + "\n}\n"

with open(path, "w") as f:
    f.write(code)
print("Updated AdminPortalScreen.kt successfully")
