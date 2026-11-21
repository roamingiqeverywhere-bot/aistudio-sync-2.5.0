path = "app/src/main/java/com/example/data/Models.kt"
with open(path, "r") as f:
    code = f.read()

target = """data class TravelPackage(  val id: String,  val title: String,  val destination: String,  val durationDays: Int,  val priceInr: Int,  val category: String,  val organizer: String,  val imageUrl: String,  val includesStay: Boolean,  val includesTransport: Boolean,  val maxGroupSize: Int,  val bookedCount: Int,  val isRoamingIQOrganized: Boolean,  val itineraryDays: List<String> = listOf("Day 1: Arrival & North Goa", "Day 2: South Goa & Beaches", "Day 3: Panjim & Departure"),  val inclusions: List<String> = listOf("3-star resort stay", "Daily breakfast & dinner", "Guided AC transport", "Watersports ticket"),  val exclusions: List<String> = listOf("Flight/train tickets", "Personal expenses", "Camera fees"))"""

replacement = """data class TravelPackage(
  val id: String,
  val title: String,
  val destination: String,
  val durationDays: Int,
  val priceInr: Int,
  val category: String,
  val categoryId: String = "cat_adventure",
  val organizer: String,
  val imageUrl: String,
  val images: MutableList<String> = mutableListOf(imageUrl, "https://images.unsplash.com/photo-1566073771259-6a8506099945?w=800", "https://images.unsplash.com/photo-1582719478250-c89cae4dc85b?w=800"),
  val includesStay: Boolean,
  val includesTransport: Boolean,
  val maxGroupSize: Int,
  val bookedCount: Int,
  val isRoamingIQOrganized: Boolean,
  var publicationStatus: String = "PUBLISHED",
  var isFeatured: Boolean = false,
  val itineraryDays: List<String> = listOf("Day 1: Arrival & North Goa", "Day 2: South Goa & Beaches", "Day 3: Panjim & Departure"),
  val itineraryItems: MutableList<ItineraryItem> = mutableListOf(
    ItineraryItem(1, "09:00 AM", "01:00 PM", "Arrival & Hotel Check-in", "Welcome briefing and scenic coastal check-in.", "Goa Beach Resort", "https://images.unsplash.com/photo-1566073771259-6a8506099945?w=600", "4 hours", 0, true),
    ItineraryItem(2, "10:00 AM", "04:00 PM", "Water Sports & Island Tour", "Scuba diving, parasailing, and banana boat rides.", "Grand Island", "https://images.unsplash.com/photo-1544551763-46a013bb70d5?w=600", "6 hours", 2500, true),
    ItineraryItem(3, "11:00 AM", "02:00 PM", "Heritage Walk & Spice Tour", "Explore Latin Quarter (Fontainhas) and spice farm lunch.", "Panjim", "https://images.unsplash.com/photo-1582719478250-c89cae4dc85b?w=600", "3 hours", 1200, true)
  ),
  val attractions: MutableList<PackageAttraction> = mutableListOf(
    PackageAttraction("Aguada Fort", "17th-century Portuguese fort overlooking the Mandovi River and Arabian Sea.", "https://images.unsplash.com/photo-1582719478250-c89cae4dc85b?w=600", "Sinquerim, Goa", "9:30 AM - 6:00 PM", 50)
  ),
  val places: MutableList<PackagePlace> = mutableListOf(
    PackagePlace("Calangute Beach", "Queen of Beaches, renowned for vibrant shacks and water sports.", "https://images.unsplash.com/photo-1507525428034-b723cf961d3e?w=600", "North Goa", "3 hours", "https://maps.google.com")
  ),
  val restaurants: MutableList<PackageRestaurant> = mutableListOf(
    PackageRestaurant("Pescatore Beach Shack", "Goan Seafood & Continental", "Direct beach dining with live music and fresh catch.", "https://images.unsplash.com/photo-1544620347-c4fd4a3d5957?w=600", "₹₹₹", "Candolim Beach Road")
  ),
  val activities: MutableList<PackageActivity> = mutableListOf(
    PackageActivity("Scuba Diving at Grand Island", "PADI certified instructor-led underwater exploration.", "https://images.unsplash.com/photo-1544551763-46a013bb70d5?w=600", "4 hours", 2500, true)
  ),
  val nightlife: MutableList<PackageNightlife> = mutableListOf(
    PackageNightlife("Tito's Lane", "Club", "Famous nightlife strip with legendary clubs and bars.", "https://images.unsplash.com/photo-1512343879784-a960bf40e7f2?w=600", "21+", 1500)
  ),
  val inclusions: List<String> = listOf("3-star resort stay", "Daily breakfast & dinner", "Guided AC transport", "Watersports ticket"),
  val exclusions: List<String> = listOf("Flight/train tickets", "Personal expenses", "Camera fees"),
  val cancellationPolicy: String = "Free cancellation up to 7 days before departure. 50% refund up to 3 days prior."
)"""

if target in code:
    code = code.replace(target, replacement, 1)
    with open(path, "w") as f:
        f.write(code)
    print("Enhanced TravelPackage successfully")
else:
    print("Target not found")
