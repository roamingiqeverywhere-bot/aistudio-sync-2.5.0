package com.example.ui.viewmodel

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.*
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * UI State representing the user's real-time device location status.
 */
sealed interface LocationUiState {
  object Initial : LocationUiState
  object Loading : LocationUiState
  data class Success(
    val coordinates: LatLng,
    val accuracyMeters: Float = 0f,
    val timestamp: Long = System.currentTimeMillis()
  ) : LocationUiState
  data class PermissionRequired(val message: String = "Location permission is required to track your current coordinates on RoamingIQ.") : LocationUiState
  data class Error(val message: String) : LocationUiState
}

/**
 * ViewModel responsible for tracking and streaming device coordinates using
 * Google Play Services FusedLocationProviderClient for the RoamingIQ map interface.
 */
class LocationViewModel(application: Application) : AndroidViewModel(application) {

  private val fusedLocationClient: FusedLocationProviderClient =
    LocationServices.getFusedLocationProviderClient(application)

  private val _locationState = MutableStateFlow<LocationUiState>(LocationUiState.Initial)
  val locationState: StateFlow<LocationUiState> = _locationState.asStateFlow()

  private val _currentCoordinates = MutableStateFlow<LatLng?>(null)
  val currentCoordinates: StateFlow<LatLng?> = _currentCoordinates.asStateFlow()

  private val _isTracking = MutableStateFlow(false)
  val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

  private var locationCallback: LocationCallback? = null

  /**
   * Checks whether ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION has been granted.
   */
  fun hasLocationPermission(context: Context = getApplication()): Boolean {
    val fineGranted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val coarseGranted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    return fineGranted || coarseGranted
  }

  /**
   * Fetches the last known or immediate current location.
   */
  @SuppressLint("MissingPermission")
  fun fetchCurrentLocation(context: Context = getApplication()) {
    if (!hasLocationPermission(context)) {
      _locationState.value = LocationUiState.PermissionRequired()
      return
    }

    _locationState.value = LocationUiState.Loading

    try {
      fusedLocationClient.getCurrentLocation(
        Priority.PRIORITY_HIGH_ACCURACY,
        null
      ).addOnSuccessListener { location: Location? ->
        if (location != null) {
          val latLng = LatLng(location.latitude, location.longitude)
          _currentCoordinates.value = latLng
          _locationState.value = LocationUiState.Success(
            coordinates = latLng,
            accuracyMeters = location.accuracy
          )
        } else {
          // Fallback to lastLocation if immediate fix is null
          fusedLocationClient.lastLocation.addOnSuccessListener { lastLoc: Location? ->
            if (lastLoc != null) {
              val latLng = LatLng(lastLoc.latitude, lastLoc.longitude)
              _currentCoordinates.value = latLng
              _locationState.value = LocationUiState.Success(
                coordinates = latLng,
                accuracyMeters = lastLoc.accuracy
              )
            } else {
              _locationState.value = LocationUiState.Error("Unable to retrieve GPS coordinates. Ensure location services are turned on.")
            }
          }.addOnFailureListener { e ->
            _locationState.value = LocationUiState.Error(e.message ?: "Failed to fetch location.")
          }
        }
      }.addOnFailureListener { exception ->
        _locationState.value = LocationUiState.Error(exception.message ?: "Location request failed.")
      }
    } catch (e: SecurityException) {
      _locationState.value = LocationUiState.PermissionRequired(e.message ?: "Location permission error.")
    }
  }

  /**
   * Starts periodic location tracking for continuous map position updates.
   */
  @SuppressLint("MissingPermission")
  fun startContinuousTracking(
    context: Context = getApplication(),
    intervalMillis: Long = 10000L,
    minUpdateDistanceMeters: Float = 10f
  ) {
    if (!hasLocationPermission(context)) {
      _locationState.value = LocationUiState.PermissionRequired()
      return
    }

    if (_isTracking.value) return

    val locationRequest = LocationRequest.Builder(
      Priority.PRIORITY_HIGH_ACCURACY,
      intervalMillis
    ).apply {
      setMinUpdateIntervalMillis(intervalMillis / 2)
      setMinUpdateDistanceMeters(minUpdateDistanceMeters)
      setWaitForAccurateLocation(false)
    }.build()

    locationCallback = object : LocationCallback() {
      override fun onLocationResult(result: LocationResult) {
        val lastLocation = result.lastLocation ?: return
        val latLng = LatLng(lastLocation.latitude, lastLocation.longitude)
        _currentCoordinates.value = latLng
        _locationState.value = LocationUiState.Success(
          coordinates = latLng,
          accuracyMeters = lastLocation.accuracy
        )
      }
    }

    try {
      fusedLocationClient.requestLocationUpdates(
        locationRequest,
        locationCallback!!,
        Looper.getMainLooper()
      )
      _isTracking.value = true
    } catch (e: SecurityException) {
      _locationState.value = LocationUiState.PermissionRequired(e.message ?: "Security exception on location updates.")
    }
  }

  /**
   * Stops periodic location tracking.
   */
  fun stopContinuousTracking() {
    locationCallback?.let {
      fusedLocationClient.removeLocationUpdates(it)
      locationCallback = null
    }
    _isTracking.value = false
  }

  /**
   * Callback invoked from UI when permission dialog finishes.
   */
  fun onPermissionResult(isGranted: Boolean, context: Context = getApplication()) {
    if (isGranted) {
      fetchCurrentLocation(context)
      startContinuousTracking(context)
    } else {
      _locationState.value = LocationUiState.PermissionRequired()
    }
  }

  override fun onCleared() {
    super.onCleared()
    stopContinuousTracking()
  }
}
