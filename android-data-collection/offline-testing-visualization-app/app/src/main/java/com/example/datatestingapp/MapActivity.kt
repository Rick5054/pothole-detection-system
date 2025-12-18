package com.example.datatestingapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.example.datatestingapp.databinding.ActivityMapBinding
import com.example.datatestingapp.repository.TrackingRepository
import com.google.android.gms.location.*
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Overlay
import java.util.Locale
import kotlin.math.min

class MapActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMapBinding
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var myLocationOverlay: MyLocationNewOverlay
    private lateinit var locationCallback: LocationCallback
    private var potholes: List<TrackingRepository.PotholeInfo> = emptyList()
    private var currentLocation: Location? = null
    
    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        when {
            permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> {
                setupMyLocation()
                startLocationUpdates()
            }
            else -> {
                Toast.makeText(this, R.string.location_permission_required, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize osmdroid configuration
        Configuration.getInstance().load(this, getPreferences(Context.MODE_PRIVATE))
        
        binding = ActivityMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        setupLocationCallback()
        
        setupMap()
        setupButtons()
        loadPotholes()
        requestLocationPermission()
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    Log.d(TAG, "Location update: ${location.latitude}, ${location.longitude}, Accuracy: ${location.accuracy}m")
                    currentLocation = location
                    updateLocationUI(location)
                }
            }
        }
    }

    private fun updateLocationUI(location: Location) {
        binding.btnMyLocation.alpha = 1.0f // Make button fully visible when location is available
        
        // Update location info in UI
        binding.mapView.overlays.removeAll { it is Marker && it.id == "current_location" }
        
        val locationMarker = Marker(binding.mapView).apply {
            id = "current_location"
            position = GeoPoint(location.latitude, location.longitude)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "Current Location"
            snippet = """
                Accuracy: ±${location.accuracy.toInt()}m
                Lat: ${String.format(Locale.US, "%.6f", location.latitude)}
                Long: ${String.format(Locale.US, "%.6f", location.longitude)}
            """.trimIndent()
        }
        binding.mapView.overlays.add(locationMarker)
        binding.mapView.invalidate()
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
            .setMinUpdateDistanceMeters(1f) // Minimum 1 meter movement
            .setMaxUpdateDelayMillis(10000) // Maximum 10 seconds delay
            .build()

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )
    }

    private fun stopLocationUpdates() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun setupMap() {
        binding.mapView.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(DEFAULT_ZOOM)
            
            // Configure zoom controls
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
        }
        
        myLocationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), binding.mapView).apply {
            enableMyLocation()
            enableFollowLocation()
            binding.mapView.overlays.add(this)
        }
    }

    private fun setupButtons() {
        binding.btnZoomIn.setOnClickListener {
            binding.mapView.controller.zoomIn()
        }
        
        binding.btnZoomOut.setOnClickListener {
            binding.mapView.controller.zoomOut()
        }
        
        binding.btnPotholes.setOnClickListener {
            if (potholes.isNotEmpty()) {
                val firstPothole = potholes.first()
                Log.d(TAG, "Navigating to pothole at: ${firstPothole.latitude}, ${firstPothole.longitude}")
                
                binding.mapView.controller.apply {
                    setZoom(DEFAULT_ZOOM)
                    animateTo(GeoPoint(firstPothole.latitude, firstPothole.longitude))
                }
                
                Toast.makeText(this, "Moving to pothole location", Toast.LENGTH_SHORT).show()
            } else {
                Log.w(TAG, "No potholes available to navigate to")
                Toast.makeText(this, "No potholes available", Toast.LENGTH_SHORT).show()
            }
        }
        
        binding.btnMyLocation.apply {
            alpha = 0.5f // Start with semi-transparent until location is available
            setOnClickListener {
                if (ActivityCompat.checkSelfPermission(this@MapActivity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(this@MapActivity, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    Log.w(TAG, "Location permissions not granted")
                    Toast.makeText(this@MapActivity, R.string.location_permission_required, Toast.LENGTH_LONG).show()
                    requestLocationPermission()
                    return@setOnClickListener
                }

                currentLocation?.let { location ->
                    Log.d(TAG, "Moving to current location: ${location.latitude}, ${location.longitude}, Accuracy: ${location.accuracy}m")
                    binding.mapView.controller.apply {
                        setZoom(DEFAULT_ZOOM)
                        animateTo(GeoPoint(location.latitude, location.longitude))
                    }
                    Toast.makeText(this@MapActivity, 
                        "Current location (±${location.accuracy.toInt()}m)", 
                        Toast.LENGTH_SHORT
                    ).show()
                } ?: run {
                    Toast.makeText(this@MapActivity, "Waiting for precise location...", Toast.LENGTH_SHORT).show()
                    startLocationUpdates() // Restart updates if no location available
                }
            }
        }
    }

    private fun loadPotholes() {
        potholes = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(EXTRA_POTHOLES, TrackingRepository.PotholeInfo::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(EXTRA_POTHOLES)
        } ?: emptyList()
        
        Log.d(TAG, "Loaded ${potholes.size} potholes")
        
        // Add markers for each pothole
        potholes.forEach { pothole ->
            val marker = Marker(binding.mapView).apply {
                position = GeoPoint(pothole.latitude, pothole.longitude)
                title = "Pothole (Row ${pothole.rowNumber})"
                snippet = """
                    Detected at: ${pothole.getFormattedTime()}
                    Location: ${String.format(Locale.US, "%.6f", pothole.latitude)}, ${String.format(Locale.US, "%.6f", pothole.longitude)}
                """.trimIndent()
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = resources.getDrawable(R.drawable.ic_pothole, theme)?.apply {
                    setTint(0xFF4CAF50.toInt()) // Green color
                }
            }
            binding.mapView.overlays.add(marker)
        }
        
        // Center map on first pothole if available
        if (potholes.isNotEmpty()) {
            val firstPothole = potholes.first()
            Log.d(TAG, "Centering map on first pothole: ${firstPothole.latitude}, ${firstPothole.longitude}")
            binding.mapView.controller.apply {
                setZoom(DEFAULT_ZOOM)
                setCenter(GeoPoint(firstPothole.latitude, firstPothole.longitude))
            }
        } else {
            Log.d(TAG, "No potholes to display on map")
        }
    }

    private fun requestLocationPermission() {
        locationPermissionRequest.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ))
    }

    private fun setupMyLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            myLocationOverlay.enableMyLocation()
        }
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
        startLocationUpdates()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.onPause()
        stopLocationUpdates()
    }

    companion object {
        private const val TAG = "MapActivity"
        private const val EXTRA_POTHOLES = "extra_potholes"
        private const val DEFAULT_ZOOM = 18.0
        
        fun createIntent(context: Context, potholes: List<TrackingRepository.PotholeInfo>): Intent {
            return Intent(context, MapActivity::class.java).apply {
                putParcelableArrayListExtra(EXTRA_POTHOLES, ArrayList(potholes))
            }
        }
    }
} 