package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.Destination
import com.example.data.RoamingRepository
import com.example.ui.theme.*
import com.example.ui.viewmodel.LocationUiState
import com.example.ui.viewmodel.LocationViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.shouldShowRationale
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch

/**
 * Returns accurate geographic coordinates for Maharashtra tourist destinations,
 * with regional coordinates for Western Ghats, Konkan, and Vidarbha.
 */
fun getDestinationCoordinates(destination: Destination): LatLng {
  val lat = destination.latitude
  val lng = destination.longitude
  if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0 && (lat != 0.0 || lng != 0.0)) {
    return LatLng(lat, lng)
  }
  return when (destination.name.lowercase().trim()) {
    "guhagar" -> LatLng(17.4883, 73.1932)
    "mahabaleshwar" -> LatLng(17.9237, 73.6586)
    "lonavala", "lonavala & khandala" -> LatLng(18.7557, 73.4091)
    "alibaug" -> LatLng(18.6414, 72.8722)
    "ganpatipule" -> LatLng(17.1458, 73.2678)
    "shirdi" -> LatLng(19.7667, 74.4762)
    "pune" -> LatLng(18.5204, 73.8567)
    "mumbai" -> LatLng(19.0760, 72.8777)
    "nashik" -> LatLng(19.9975, 73.7898)
    "kolhapur" -> LatLng(16.7050, 74.2433)
    "chhatrapati sambhajinagar", "aurangabad" -> LatLng(19.8762, 75.3433)
    "tarkarli", "malvan" -> LatLng(16.0371, 73.4913)
    "tadoba", "tadoba andhari" -> LatLng(20.2458, 79.3040)
    "ratnagiri" -> LatLng(16.9902, 73.3120)
    "matheran" -> LatLng(18.9865, 73.2679)
    "panchgani" -> LatLng(17.9237, 73.8016)
    "igatpuri" -> LatLng(19.6967, 73.5606)
    "bhandardara" -> LatLng(19.5385, 73.7583)
    "lavasa" -> LatLng(18.4097, 73.5074)
    "amboli" -> LatLng(15.9614, 73.9984)
    "murud janjira", "murud" -> LatLng(18.3039, 72.9647)
    "dapoli" -> LatLng(17.7610, 73.1847)
    "velneshwar" -> LatLng(17.3872, 73.2039)
    "kashid" -> LatLng(18.4419, 72.9094)
    "diveagar" -> LatLng(18.1747, 72.9972)
    "harihareshwar" -> LatLng(17.9944, 73.0244)
    "khandala" -> LatLng(18.7617, 73.3667)
    "karjat" -> LatLng(18.9100, 73.3283)
    "wai" -> LatLng(17.9497, 73.8906)
    "satara" -> LatLng(17.6805, 74.0183)
    "sindhudurg" -> LatLng(16.1130, 73.5594)
    "sawantwadi" -> LatLng(15.9042, 73.8200)
    "vengurla" -> LatLng(15.8644, 73.6339)
    "kunkeshwar" -> LatLng(16.3389, 73.3761)
    "vijaydurg" -> LatLng(16.5583, 73.3361)
    "raigad" -> LatLng(18.2356, 73.4414)
    "pratapgad" -> LatLng(17.9333, 73.5833)
    "sinhagad" -> LatLng(18.3661, 73.7558)
    "harishchandragad" -> LatLng(19.3872, 73.7778)
    "kalsubai" -> LatLng(19.6017, 73.7100)
    "ajanta" -> LatLng(20.5519, 75.7033)
    "ellora" -> LatLng(20.0268, 75.1780)
    "lonar" -> LatLng(19.9756, 76.5064)
    "trimbakeshwar" -> LatLng(19.9328, 73.5306)
    "bhimashankar" -> LatLng(19.0722, 73.5356)
    "grishneshwar" -> LatLng(20.0242, 75.1706)
    "tuljapur" -> LatLng(18.0050, 76.0800)
    "pandharpur" -> LatLng(17.6778, 75.3289)
    "chikhaldara" -> LatLng(21.4014, 77.3244)
    "jawhar" -> LatLng(19.9142, 73.2322)
    "malsej ghat" -> LatLng(19.3444, 73.7722)
    "pench" -> LatLng(21.6556, 79.2319)
    "goa" -> LatLng(15.2993, 74.1240)
    else -> {
      val hash = Math.abs(destination.name.hashCode())
      val lat = 16.5 + (hash % 450) / 100.0
      val lng = 73.0 + ((hash / 100) % 550) / 100.0
      LatLng(lat, lng)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun MapScreen(
  onBack: () -> Unit,
  initialDestination: Destination? = null,
  onSelectDestination: (Destination) -> Unit,
  locationViewModel: LocationViewModel = viewModel()
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()

  // Ensure Google Maps API key from BuildConfig is retrieved and verified
  val mapsApiKey = remember { BuildConfig.GOOGLE_MAPS_API_KEY }
  val isApiKeyConfigured = remember(mapsApiKey) { mapsApiKey.isNotBlank() }

  // Accompanist Permissions integration for ACCESS_FINE_LOCATION
  val fineLocationPermissionState = rememberPermissionState(
    permission = Manifest.permission.ACCESS_FINE_LOCATION
  ) { isGranted ->
    locationViewModel.onPermissionResult(isGranted, context)
    if (isGranted) {
      locationViewModel.fetchCurrentLocation(context)
      locationViewModel.startContinuousTracking(context)
      Toast.makeText(context, "Location permission granted. Tracking live coordinates.", Toast.LENGTH_SHORT).show()
    } else {
      Toast.makeText(context, "Location permission denied. Map running in destination mode.", Toast.LENGTH_SHORT).show()
    }
  }

  // Ensure the app has ACCESS_FINE_LOCATION before starting LocationViewModel updates
  LaunchedEffect(fineLocationPermissionState.status.isGranted) {
    if (fineLocationPermissionState.status.isGranted) {
      locationViewModel.fetchCurrentLocation(context)
      locationViewModel.startContinuousTracking(context)
    }
  }

  // Location tracking state from LocationViewModel
  val userCoordinates by locationViewModel.currentCoordinates.collectAsStateWithLifecycle()
  val locationUiState by locationViewModel.locationState.collectAsStateWithLifecycle()
  val isTracking by locationViewModel.isTracking.collectAsStateWithLifecycle()

  LaunchedEffect(Unit) {
    RoamingRepository.fetchDestinationsFromBackend()
  }

  val allDestinations by RoamingRepository.destinationsFlow.collectAsState()
  var selectedCategory by remember { mutableStateOf("All") }
  var currentSelectedDestination by remember {
    mutableStateOf(initialDestination ?: allDestinations.firstOrNull())
  }

  val filteredDestinations = remember(selectedCategory, allDestinations) {
    when (selectedCategory) {
      "All" -> allDestinations
      "Beach" -> allDestinations.filter { it.category.contains("Beach", ignoreCase = true) }
      "Hills" -> allDestinations.filter { it.category.contains("Hills", ignoreCase = true) }
      "Heritage" -> allDestinations.filter { it.category.contains("Heritage", ignoreCase = true) || it.category.contains("Fort", ignoreCase = true) }
      "Nature" -> allDestinations.filter { it.category.contains("Nature", ignoreCase = true) }
      else -> allDestinations
    }
  }

  // Camera State initialized to selected destination, user coordinates, or Maharashtra center
  val startCoords = remember(currentSelectedDestination, userCoordinates) {
    currentSelectedDestination?.let { getDestinationCoordinates(it) }
      ?: userCoordinates
      ?: LatLng(18.5204, 73.8567)
  }
  val cameraPositionState = rememberCameraPositionState {
    position = CameraPosition.fromLatLngZoom(startCoords, if (initialDestination != null) 11f else 8f)
  }

  // Map settings
  var mapType by remember { mutableStateOf(MapType.NORMAL) }
  val mapUiSettings = remember {
    MapUiSettings(
      zoomControlsEnabled = false,
      compassEnabled = true,
      myLocationButtonEnabled = false,
      mapToolbarEnabled = true
    )
  }
  val isLocationGranted = fineLocationPermissionState.status.isGranted
  val mapProperties = remember(mapType, isLocationGranted) {
    MapProperties(
      mapType = mapType,
      isTrafficEnabled = false,
      isMyLocationEnabled = isLocationGranted
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = currentSelectedDestination?.name?.let { "$it Map" } ?: "Interactive Map",
              fontWeight = FontWeight.Bold,
              fontSize = 18.sp,
              color = TextPrimary
            )
            Text(
              text = if (isApiKeyConfigured) {
                "Google Maps SDK Ready"
              } else {
                "Google Maps API Key Not Configured"
              },
              fontSize = 11.sp,
              color = if (isApiKeyConfigured) TealAccent else StatusRed
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("map_screen_back_button")
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = "Back",
              tint = TextPrimary
            )
          }
        },
        actions = {
          // Toggle Map Type (Normal / Satellite / Terrain)
          IconButton(
            onClick = {
              mapType = when (mapType) {
                MapType.NORMAL -> MapType.HYBRID
                MapType.HYBRID -> MapType.TERRAIN
                else -> MapType.NORMAL
              }
            },
            modifier = Modifier.testTag("map_type_toggle_button")
          ) {
            Icon(
              imageVector = Icons.Default.Layers,
              contentDescription = "Toggle Map Type",
              tint = TealAccent
            )
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MidnightBg)
      )
    }
  ) { paddingValues ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(paddingValues)
        .background(MidnightBg)
    ) {
      // GoogleMap Composable
      GoogleMap(
        modifier = Modifier
          .fillMaxSize()
          .testTag("google_map_view"),
        cameraPositionState = cameraPositionState,
        properties = mapProperties,
        uiSettings = mapUiSettings,
        onMapClick = {
          // Unselect to view wide map
        }
      ) {
        // User Current Location Marker (tracked via LocationViewModel)
        userCoordinates?.let { userPos ->
          Marker(
            state = rememberMarkerState(key = "user_device_location", position = userPos),
            title = "Your Current Location",
            snippet = "Live GPS: %.4f° N, %.4f° E".format(userPos.latitude, userPos.longitude)
          )
        }

        // Destination Markers
        filteredDestinations.forEach { dest ->
          val position = getDestinationCoordinates(dest)
          Marker(
            state = rememberMarkerState(key = dest.id, position = position),
            title = dest.name,
            snippet = "${dest.district.ifBlank { dest.state }} • ₹${dest.sampleBudgetPerDay}/day",
            onClick = {
              currentSelectedDestination = dest
              coroutineScope.launch {
                cameraPositionState.animate(
                  CameraUpdateFactory.newLatLngZoom(position, 12f),
                  800
                )
              }
              false // show default info window
            }
          )
        }
      }

      // Top Floating Destination Category Filter Chips
      Column(
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth()
          .padding(top = 8.dp)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          listOf("All", "Beach", "Hills", "Heritage", "Nature").forEach { category ->
            val isSelected = selectedCategory == category
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = if (isSelected) ElectricOrange else MidnightCardElevated.copy(alpha = 0.9f),
              border = BorderStroke(1.dp, if (isSelected) ElectricOrange else BorderMidnight),
              modifier = Modifier
                .clickable { selectedCategory = category }
                .testTag("map_category_$category")
            ) {
              Text(
                text = category,
                color = if (isSelected) Color.White else TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
              )
            }
          }
        }

        // Live Location Status Pill or Permission Prompt
        if (isLocationGranted && userCoordinates != null) {
          userCoordinates?.let { userPos ->
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MidnightCardElevated.copy(alpha = 0.92f),
              border = BorderStroke(1.dp, TealAccent.copy(alpha = 0.5f)),
              modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clickable {
                  coroutineScope.launch {
                    cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(userPos, 14f), 600)
                  }
                }
                .testTag("user_coordinates_pill")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(TealAccent)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "Live GPS: %.4f° N, %.4f° E".format(userPos.latitude, userPos.longitude),
                  fontSize = 11.sp,
                  color = TextPrimary,
                  fontWeight = FontWeight.Medium
                )
              }
            }
          }
        } else if (!isLocationGranted) {
          Spacer(modifier = Modifier.height(6.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MidnightCardElevated.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, ElectricOrange.copy(alpha = 0.5f)),
            modifier = Modifier
              .align(Alignment.CenterHorizontally)
              .clickable { fineLocationPermissionState.launchPermissionRequest() }
              .testTag("location_permission_banner")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                imageVector = Icons.Default.LocationSearching,
                contentDescription = null,
                tint = ElectricOrange,
                modifier = Modifier.size(16.dp)
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = if (fineLocationPermissionState.status.shouldShowRationale) {
                  "Allow location to track route & nearby spots (Tap)"
                } else {
                  "Tap to enable live GPS location"
                },
                fontSize = 11.sp,
                color = TextPrimary,
                fontWeight = FontWeight.Medium
              )
            }
          }
        }
      }

      // Map Control Floating Buttons (Zoom In, Zoom Out, Live Location / Recenter)
      Column(
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        FloatingActionButton(
          onClick = {
            coroutineScope.launch {
              cameraPositionState.animate(CameraUpdateFactory.zoomIn(), 300)
            }
          },
          modifier = Modifier
            .size(44.dp)
            .testTag("map_zoom_in_button"),
          containerColor = MidnightCardElevated.copy(alpha = 0.95f),
          contentColor = TextPrimary,
          shape = CircleShape
        ) {
          Icon(Icons.Default.Add, contentDescription = "Zoom In", modifier = Modifier.size(20.dp))
        }

        FloatingActionButton(
          onClick = {
            coroutineScope.launch {
              cameraPositionState.animate(CameraUpdateFactory.zoomOut(), 300)
            }
          },
          modifier = Modifier
            .size(44.dp)
            .testTag("map_zoom_out_button"),
          containerColor = MidnightCardElevated.copy(alpha = 0.95f),
          contentColor = TextPrimary,
          shape = CircleShape
        ) {
          Icon(Icons.Default.Remove, contentDescription = "Zoom Out", modifier = Modifier.size(20.dp))
        }

        FloatingActionButton(
          onClick = {
            if (!fineLocationPermissionState.status.isGranted) {
              fineLocationPermissionState.launchPermissionRequest()
            } else {
              userCoordinates?.let { userPos ->
                coroutineScope.launch {
                  cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(userPos, 14f), 600)
                }
              } ?: run {
                locationViewModel.fetchCurrentLocation(context)
                currentSelectedDestination?.let { dest ->
                  val coords = getDestinationCoordinates(dest)
                  coroutineScope.launch {
                    cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(coords, 12f), 600)
                  }
                }
              }
            }
          },
          modifier = Modifier
            .size(44.dp)
            .testTag("map_recenter_button"),
          containerColor = if (isLocationGranted) TealAccent else MidnightCardElevated.copy(alpha = 0.95f),
          contentColor = if (isLocationGranted) MidnightBg else TealAccent,
          shape = CircleShape
        ) {
          Icon(Icons.Default.MyLocation, contentDescription = "Track My Location", modifier = Modifier.size(20.dp))
        }
      }

      // Bottom Preview Card for Active Destination
      currentSelectedDestination?.let { dest ->
        Card(
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("map_destination_bottom_card"),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated.copy(alpha = 0.96f)),
          border = BorderStroke(1.dp, BorderMidnight),
          shape = RoundedCornerShape(16.dp)
        ) {
          Column(modifier = Modifier.padding(14.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              AsyncImage(
                model = dest.imageUrl,
                contentDescription = dest.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(64.dp)
                  .clip(RoundedCornerShape(10.dp))
              )

              Column(modifier = Modifier.weight(1f)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(
                    text = dest.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ElectricOrange.copy(alpha = 0.15f)
                  ) {
                    Text(
                      text = dest.category,
                      fontSize = 11.sp,
                      color = ElectricOrange,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                  }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                  text = "${dest.district.ifBlank { dest.state }} • ₹${dest.sampleBudgetPerDay}/day",
                  fontSize = 12.sp,
                  color = TextSecondary
                )

                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(top = 2.dp)
                ) {
                  Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(14.dp)
                  )
                  Spacer(modifier = Modifier.width(3.dp))
                  Text(
                    text = "${dest.rating} Rating",
                    fontSize = 11.sp,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium
                  )
                }
              }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action Buttons
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              OutlinedButton(
                onClick = {
                  val coords = getDestinationCoordinates(dest)
                  val gmmIntentUri = Uri.parse("google.navigation:q=${coords.latitude},${coords.longitude}")
                  val mapIntent = Intent(Intent.ACTION_VIEW, gmmIntentUri)
                  mapIntent.setPackage("com.google.android.apps.maps")
                  if (mapIntent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(mapIntent)
                  } else {
                    val browserUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${coords.latitude},${coords.longitude}")
                    context.startActivity(Intent(Intent.ACTION_VIEW, browserUri))
                  }
                },
                modifier = Modifier
                  .weight(1f)
                  .testTag("map_navigate_external_button"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, TealAccent.copy(alpha = 0.6f))
              ) {
                Icon(
                  imageVector = Icons.Default.Directions,
                  contentDescription = null,
                  tint = TealAccent,
                  modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Directions", fontSize = 13.sp, color = TealAccent)
              }

              Button(
                onClick = { onSelectDestination(dest) },
                modifier = Modifier
                  .weight(1f)
                  .testTag("map_view_details_button"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange)
              ) {
                Text("View Details", fontSize = 13.sp, color = Color.White)
              }
            }
          }
        }
      }
    }
  }
}
