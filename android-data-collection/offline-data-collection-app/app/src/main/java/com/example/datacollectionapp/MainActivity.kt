package com.example.datacollectionapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.FloatingActionButton
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Scaffold
import androidx.compose.material.SnackbarHost
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
import androidx.compose.material.TopAppBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.datacollectionapp.ui.theme.DataCollectionAppTheme
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

// --- Sealed class for file actions ---
sealed class FileAction {
    data object Open : FileAction()
    data object Share : FileAction()
    data object Delete : FileAction()
}

// --- Data model for the collected sensor data. ---
data class CollectedData(
    val index: Int,
    val timestamp: Double,
    val latitude: Double,
    val longitude: Double,
    val speed: Float,
    val accelerometerX: Float,
    val accelerometerY: Float,
    val accelerometerZ: Float,
    val gyroX: Float,
    val gyroY: Float,
    val gyroZ: Float,
    val potholes: Boolean
)

// --- MainActivity ---
class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null

    // Fused Location Provider objects.
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationRequest: LocationRequest
    private lateinit var locationCallback: LocationCallback

    private var dataCollectionJob: Job? = null

    private var lastLocation: Location? = null
    private var currentLocation = mutableStateOf(GeoPoint(0.0, 0.0))

    // Raw sensor values.
    private var accelerometerValues = FloatArray(3) { 0f }
    private var gyroscopeValues = FloatArray(3) { 0f }

    // Collected data list.
    private val collectedDataList = mutableStateOf<List<CollectedData>>(emptyList())
    private var sampleIndex = 0
    private var potholeFlag by mutableStateOf(false)
    private var isCollecting by mutableStateOf(false)

    // Holds the URI for the selected save directory.
    private var csvDirectoryUri: Uri? by mutableStateOf(null)

    // Save/retrieve last selected CSV directory URI in SharedPreferences.
    private fun saveLastCsvDirectory(uri: Uri) {
        getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_csv_directory", uri.toString())
            .apply()
    }

    private fun getLastCsvDirectory(): Uri? {
        val uriString = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getString("last_csv_directory", null)
        return uriString?.let { Uri.parse(it) }
    }

    // Launcher for directory selection.
    private val directoryPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            csvDirectoryUri = uri
            saveLastCsvDirectory(uri)
            Toast.makeText(this, "Selected directory: $uri", Toast.LENGTH_SHORT).show()
        }
    }

    // Launcher for location permission.
    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startLocationUpdates()
        } else {
            Toast.makeText(this, "Location permission not granted", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // OSMDroid configuration.
        val ctx = applicationContext
        val sp = ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        Configuration.getInstance().load(ctx, sp)
        Configuration.getInstance().userAgentValue = packageName

        enableEdgeToEdge()

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        // Initialize Fused Location Provider.
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createLocationRequest()
        createLocationCallback()

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            startLocationUpdates()
        }

        // Retrieve last CSV directory if available.
        csvDirectoryUri = getLastCsvDirectory()

        setContent {
            DataCollectionAppTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = "sensorCollector") {
                    composable("sensorCollector") {
                        // Pass onRefresh lambda to recenter the map (by calling startLocationUpdates)
                        SensorCollectorScreen(
                            navController = navController,
                            collectedDataList = collectedDataList.value,
                            isCollecting = isCollecting,
                            currentLocation = currentLocation.value,
                            startDataCollection = { startDataCollection() },
                            stopDataCollection = { stopDataCollection() },
                            onPotholePressed = { onPotholePressed() },
                            directoryPickerAction = { directoryPickerLauncher.launch(null) },
                            onRefresh = { startLocationUpdates() }
                        )
                    }
                    composable("fileList") {
                        FileListScreen(csvDirectoryUri = csvDirectoryUri, navController = navController)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isCollecting) {
            accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
            gyroscope?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
        }
        startLocationUpdates()
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun createLocationRequest() {
        locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
            .setMinUpdateIntervalMillis(250L)
            .build()
    }

    private fun createLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.locations.forEach { location ->
                    lastLocation = location
                    currentLocation.value = GeoPoint(location.latitude, location.longitude)
                    Log.d("MainActivity", "Fused location: ${location.latitude}, ${location.longitude}")
                }
            }
        }
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, mainLooper)
            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                if (location != null) {
                    lastLocation = location
                    currentLocation.value = GeoPoint(location.latitude, location.longitude)
                }
            }
        }
    }

    private fun startDataCollection() {
        collectedDataList.value = emptyList()
        sampleIndex = 0
        isCollecting = true

        accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
        gyroscope?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }

        lifecycleScope.launch {
            try {
                while (isActive) {
                    val currentTimestamp = System.currentTimeMillis() / 1000.0
                    val lat = lastLocation?.latitude ?: 0.0
                    val lon = lastLocation?.longitude ?: 0.0
                    val speed = lastLocation?.speed ?: 0f

                    val data = CollectedData(
                        index = sampleIndex,
                        timestamp = currentTimestamp,
                        latitude = lat,
                        longitude = lon,
                        speed = speed,
                        accelerometerX = accelerometerValues.getOrElse(0) { 0f },
                        accelerometerY = accelerometerValues.getOrElse(1) { 0f },
                        accelerometerZ = accelerometerValues.getOrElse(2) { 0f },
                        gyroX = gyroscopeValues.getOrElse(0) { 0f },
                        gyroY = gyroscopeValues.getOrElse(1) { 0f },
                        gyroZ = gyroscopeValues.getOrElse(2) { 0f },
                        potholes = potholeFlag
                    )
                    collectedDataList.value += data
                    sampleIndex++
                    potholeFlag = false
                    delay(1000L)
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error in data collection loop", e)
            }
        }
        Toast.makeText(this, "Data collection started", Toast.LENGTH_SHORT).show()
    }

    private fun stopDataCollection() {
        isCollecting = false
        sensorManager.unregisterListener(this)
        dataCollectionJob?.cancel()
        generateCSV()
        Toast.makeText(this, "Data collection stopped and CSV saved", Toast.LENGTH_SHORT).show()
    }

    private fun onPotholePressed() {
        if (isCollecting) {
            potholeFlag = true
            Toast.makeText(this, "Pothole marked!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun generateCSV() {
        val header = "index,timestamp,latitude,longitude,speed,accelerometerX,accelerometerY,accelerometerZ,gyroX,gyroY,gyroZ,potholes"
        val csvBuilder = StringBuilder().apply {
            appendLine(header)
            collectedDataList.value.forEach { data ->
                appendLine(
                    "${data.index},${data.timestamp},${data.latitude},${data.longitude},${data.speed}," +
                            "${data.accelerometerX},${data.accelerometerY},${data.accelerometerZ}," +
                            "${data.gyroX},${data.gyroY},${data.gyroZ},${data.potholes}"
                )
            }
        }
        val csvText = csvBuilder.toString()
        if (csvDirectoryUri != null) {
            try {
                val pickedDir = DocumentFile.fromTreeUri(this, csvDirectoryUri!!)
                val fileName = "sensor_data_${System.currentTimeMillis()}.csv"
                val newFile = pickedDir?.createFile("text/csv", fileName)
                if (newFile != null) {
                    contentResolver.openOutputStream(newFile.uri)?.use { outputStream ->
                        outputStream.write(csvText.toByteArray())
                    }
                    Toast.makeText(this, "CSV saved: ${newFile.uri}", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Error creating file", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this, "Error saving CSV file", Toast.LENGTH_LONG).show()
            }
        } else {
            try {
                val file = File(filesDir, "sensor_data_${System.currentTimeMillis()}.csv")
                file.writeText(csvText)
                Toast.makeText(this, "CSV saved: ${file.absolutePath}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this, "Error saving CSV file", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event?.let {
            when (it.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> accelerometerValues = it.values.clone()
                Sensor.TYPE_GYROSCOPE -> gyroscopeValues = it.values.clone()
                else -> { /* No other sensor types handled */ }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        // No action needed.
    }

    override fun onDestroy() {
        super.onDestroy()
        stopDataCollection()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun isLocationAccurateEnough(location: Location): Boolean {
        return location.accuracy <= 3.0f &&          // Accuracy within 3 meters
               location.hasAccuracy() &&             // Has accuracy information
               location.speed >= 0f &&               // Has valid speed
               location.time > System.currentTimeMillis() - 1000L && // Fresh data
               location.provider != LocationManager.NETWORK_PROVIDER  // Prefer GPS
    }
}

// --- SensorCollectorScreen ---
@Composable
fun SensorCollectorScreen(
    navController: NavHostController,
    collectedDataList: List<CollectedData>,
    isCollecting: Boolean,
    currentLocation: GeoPoint,
    startDataCollection: () -> Unit,
    stopDataCollection: () -> Unit,
    onPotholePressed: () -> Unit,
    directoryPickerAction: () -> Unit,
    onRefresh: () -> Unit
) {
    var showCollectedData by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sensor Data Collector", style = MaterialTheme.typography.h6) },
                actions = {
                    Button(onClick = { navController.navigate("fileList") }) {
                        Text("Show Saved Files")
                    }
                },
                modifier = Modifier.semantics { contentDescription = "App Bar" }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { /* Optional recenter logic if needed */ },
                modifier = Modifier.semantics { contentDescription = "Recenter Map" }
            ) {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = "Recenter Map Icon"
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = SnackbarHostState()) }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            // LiveMapScreen now accepts an onRefresh lambda to refresh the GPS location and recenter.
            LiveMapScreen(
                userLocation = currentLocation,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxWidth().height(300.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { showCollectedData = !showCollectedData },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(if (showCollectedData) "Hide Collected Data" else "Show Collected Data")
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Button(
                    onClick = startDataCollection,
                    enabled = !isCollecting,
                    modifier = Modifier.semantics { contentDescription = "Start Data Collection" }
                ) {
                    Text("Start")
                }
                Button(
                    onClick = stopDataCollection,
                    enabled = isCollecting,
                    modifier = Modifier.semantics { contentDescription = "Stop Data Collection" }
                ) {
                    Text("Stop")
                }
                Button(
                    onClick = onPotholePressed,
                    enabled = isCollecting,
                    modifier = Modifier.semantics { contentDescription = "Mark Pothole" }
                ) {
                    Text("Potholes")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = directoryPickerAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text("Select CSV Save Path")
            }
            Spacer(modifier = Modifier.height(16.dp))
            if (showCollectedData) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Text(
                            text = "Collected Data:",
                            style = MaterialTheme.typography.h6,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    items(collectedDataList) { data ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            elevation = 4.dp
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("Index: ${data.index}", style = MaterialTheme.typography.body1)
                                Text("Time: ${data.timestamp}", style = MaterialTheme.typography.body2)
                                Text("Location: ${data.latitude}, ${data.longitude}", style = MaterialTheme.typography.body2)
                                Text("Speed: ${data.speed}", style = MaterialTheme.typography.body2)
                                Text(
                                    "Accel: [${data.accelerometerX}, ${data.accelerometerY}, ${data.accelerometerZ}]",
                                    style = MaterialTheme.typography.body2
                                )
                                Text(
                                    "Gyro: [${data.gyroX}, ${data.gyroY}, ${data.gyroZ}]",
                                    style = MaterialTheme.typography.body2
                                )
                                Text("Potholes: ${data.potholes}", style = MaterialTheme.typography.body2)
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }
            }
        }
    }
}

// --- FileListScreen with confirmation dialog ---
@Composable
fun FileListScreen(csvDirectoryUri: Uri?, navController: NavHostController) {
    val context = LocalContext.current
    var pendingAction by remember { mutableStateOf<Pair<FileAction, DocumentFile>?>(null) }
    var fileList by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }

    // Refresh file list when the CSV directory changes.
    LaunchedEffect(csvDirectoryUri) {
        fileList = csvDirectoryUri?.let { uri ->
            DocumentFile.fromTreeUri(context, uri)
                ?.listFiles()
                ?.filter { it.name?.endsWith(".csv") == true }
                ?.toList()
        } ?: emptyList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved CSV Files") },
                navigationIcon = {
                    Button(onClick = { navController.popBackStack() }) {
                        Text("Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (csvDirectoryUri == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No CSV directory selected")
                }
            } else {
                if (fileList.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("No CSV files found")
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(fileList) { file ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp)
                                    .clickable { pendingAction = FileAction.Open to file },
                                shape = RoundedCornerShape(8.dp),
                                elevation = 4.dp
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(text = file.name ?: "Unknown")
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        Button(onClick = { pendingAction = FileAction.Open to file }) {
                                            Text("Open")
                                        }
                                        Button(onClick = { pendingAction = FileAction.Share to file }) {
                                            Text("Share")
                                        }
                                        Button(onClick = { pendingAction = FileAction.Delete to file }) {
                                            Text("Delete")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Confirmation dialog for pending action.
    pendingAction?.let { (action, file) ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text("Confirm Action") },
            text = {
                Text(
                    "Are you sure you want to " +
                            when (action) {
                                FileAction.Open -> "open"
                                FileAction.Share -> "share"
                                FileAction.Delete -> "delete"
                            } +
                            " the file \"${file.name ?: "Unknown"}\"?"
                )
            },
            confirmButton = {
                Button(onClick = {
                    when (action) {
                        FileAction.Open -> {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(file.uri, "text/csv")
                                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                            }
                            if (intent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(intent)
                            } else {
                                Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
                            }
                        }
                        FileAction.Share -> {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, file.uri)
                                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share CSV"))
                        }
                        FileAction.Delete -> {
                            if (file.delete()) {
                                Toast.makeText(context, "File deleted", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Failed to delete file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    // Refresh file list after action.
                    val directory = csvDirectoryUri?.let { DocumentFile.fromTreeUri(context, it) }
                    fileList = directory?.listFiles()?.filter { it.name?.endsWith(".csv") == true }?.toList() ?: emptyList()
                    pendingAction = null
                }) {
                    Text("Yes")
                }
            },
            dismissButton = {
                Button(onClick = { pendingAction = null }) {
                    Text("No")
                }
            }
        )
    }
}

// --- LiveMapScreen ---
@Composable
fun LiveMapScreen(userLocation: GeoPoint, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var zoomedIn by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AndroidView(
            factory = { context ->
                MapView(context).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    setMultiTouchControls(true)
                    controller.setZoom(15.0)
                    controller.setCenter(userLocation)
                    overlays.clear()
                    val marker = Marker(this)
                    marker.position = userLocation
                    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    marker.title = "You are here"
                    overlays.add(marker)
                    mapViewRef = this
                }
            },
            update = { mapView ->
                mapView.controller.setCenter(userLocation)
                val marker = mapView.overlays.filterIsInstance<Marker>().firstOrNull()
                marker?.let { it.position = userLocation }
                mapView.invalidate()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .semantics { contentDescription = "Live Map" }
        )
        // Zoom button (bottom-end)
        FloatingActionButton(
            onClick = {
                if (zoomedIn) {
                    mapViewRef?.controller?.zoomOut()
                } else {
                    mapViewRef?.controller?.zoomIn()
                }
                zoomedIn = !zoomedIn
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .size(60.dp)
        ) {
            Text(if (zoomedIn) "Unzoom" else "Zoom")
        }
        // Refresh button (bottom-start)
        FloatingActionButton(
            onClick = { onRefresh() },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
                .size(60.dp)
        ) {
            Text("Refresh")
        }
    }
}
