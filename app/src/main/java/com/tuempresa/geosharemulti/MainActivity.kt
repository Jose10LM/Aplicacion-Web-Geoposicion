package com.tuempresa.geosharemulti

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.maps.android.compose.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng

/**
 * Clase principal de la actividad de la aplicación GeoShare.
 * Esta es la entrada principal de la app Android, que extiende ComponentActivity para usar Jetpack Compose.
 */
class MainActivity : ComponentActivity() {
    /**
     * Método que se ejecuta al crear la actividad.
     * Configura el contenido de la pantalla llamando a la función composable GeoShareApp.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Establece el contenido de la actividad usando Jetpack Compose
        setContent {
            GeoShareApp()
        }
    }
}

/**
 * Función composable principal de la aplicación GeoShare.
 * Maneja toda la interfaz de usuario, incluyendo el mapa, botones y lógica de ubicación.
 * @OptIn(ExperimentalMaterial3Api::class): Permite usar APIs experimentales de Material Design 3.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoShareApp() {
    // Obtiene el contexto actual de Android para acceder a recursos como servicios de ubicación
    val context = LocalContext.current
    // Crea un cliente para el proveedor de ubicación fusionada (combina GPS, WiFi, etc., para mayor precisión)
    val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    // Variable de estado para almacenar la ubicación actual como LatLng (coordenadas de latitud y longitud). Inicialmente nula.
    var location by remember { mutableStateOf<LatLng?>(null) }
    // Lista mutable de puntos que forman la ruta de seguimiento, se actualiza automáticamente en la UI
    val pathPoints = remember { mutableStateListOf<LatLng>() }
    // Variable booleana para indicar si el seguimiento de ubicación está activo o no
    var isTracking by remember { mutableStateOf(false) }
    // Almacena la última ubicación añadida a la ruta para evitar añadir puntos muy cercanos (menos de 1 metro)
    var lastAddedLocation by remember { mutableStateOf<Location?>(null) }
    // Obtiene el ID único del dispositivo Android para identificar al usuario en el servidor
    val deviceId = remember { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }

    // Lanzador para solicitar permisos de ubicación. Se recuerda entre recomposiciones de la UI.
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission() // Contrato para pedir un solo permiso
    ) { granted -> // Callback que se ejecuta después de que el usuario responda al permiso
        if (granted) { // Si el permiso fue concedido
            // Inicia las actualizaciones de ubicación y proporciona una callback para procesar cada nueva ubicación
            startLocationUpdates(fusedLocationClient) { loc ->
                // Convierte la ubicación a formato LatLng para el mapa
                location = LatLng(loc.latitude, loc.longitude)
                if (isTracking) { // Solo procesa si el seguimiento está activo
                    // Verifica si es la primera ubicación o si se ha movido más de 1 metro desde la última
                    if (lastAddedLocation == null || loc.distanceTo(lastAddedLocation!!) > 1) {
                        // Añade el punto actual a la lista de la ruta
                        pathPoints.add(location!!)
                        // Envía la ubicación al servidor AWS
                        compartirUbicacionAWS(loc.latitude, loc.longitude, deviceId)
                        // Actualiza la última ubicación añadida
                        lastAddedLocation = loc
                    }
                }
            }
        }
    }

    // Efecto que se ejecuta una sola vez al cargar la composable (Unit como clave para ejecutarlo solo una vez)
    LaunchedEffect(Unit) {
        when { // Estructura condicional para verificar el estado del permiso
            // Verifica si el permiso de ubicación fina ya está concedido
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED -> {
                // Si ya hay permiso, inicia directamente las actualizaciones de ubicación
                startLocationUpdates(fusedLocationClient) { loc ->
                    location = LatLng(loc.latitude, loc.longitude)
                    if (isTracking) {
                        if (lastAddedLocation == null || loc.distanceTo(lastAddedLocation!!) > 1) {
                            pathPoints.add(location!!)
                            compartirUbicacionAWS(loc.latitude, loc.longitude, deviceId)
                            lastAddedLocation = loc
                        }
                    }
                }
            }
            // Si no hay permiso, lanza el lanzador para pedirlo
            else -> {
                launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }

    // Estructura principal de la UI con una barra superior (Scaffold de Material Design)
    Scaffold(
        topBar = {
            // Barra superior con el título de la app
            TopAppBar(
                title = { Text("GeoShare - Mi ubicación") }
            )
        }
    ) { padding -> // Lambda que recibe el padding de la barra superior para aplicarlo al contenido
        // Contenedor principal que aplica el padding
        Box(modifier = Modifier.padding(padding)) {
            // Verifica si ya se obtuvo una ubicación válida
            if (location != null) {
                // Estado para la posición de la cámara del mapa, centrado en la ubicación actual con zoom 15 (nivel de calle)
                val cameraPositionState = rememberCameraPositionState {
                    position = CameraPosition.fromLatLngZoom(location!!, 15f)
                }

                // Columna vertical que ocupa toda la pantalla con padding
                Column(
                    modifier = Modifier
                        .fillMaxSize() // Ocupa todo el ancho y alto disponible
                        .padding(16.dp) // Padding de 16dp en todos los lados
                ) {
                    // Mapa de Google que ocupa el peso 1 (la mayor parte del espacio)
                    GoogleMap(
                        modifier = Modifier.weight(1f),
                        cameraPositionState = cameraPositionState
                    ) {
                        // Marcador (pin) en la posición actual con título descriptivo
                        Marker(
                            state = MarkerState(position = location!!),
                            title = "Estoy aquí"
                        )
                        // Itera sobre cada punto de la ruta y dibuja un círculo azul pequeño
                        pathPoints.forEach { point ->
                            Circle(
                                center = point,
                                radius = 2.0, // Radio de 2 metros
                                fillColor = androidx.compose.ui.graphics.Color.Blue, // Color de relleno azul
                                strokeColor = androidx.compose.ui.graphics.Color.Blue // Borde azul
                            )
                        }
                    }

                    // Espaciador vertical de 16dp entre el mapa y el botón
                    Spacer(modifier = Modifier.height(16.dp))

                    // Botón principal para iniciar/detener el seguimiento
                    Button(
                        onClick = {
                            // Alterna el estado de seguimiento
                            isTracking = !isTracking
                            if (isTracking && location != null) { // Si se inicia el seguimiento y hay ubicación
                                // Limpia la ruta anterior para empezar una nueva
                                pathPoints.clear()
                                // Crea un objeto Location temporal con la posición actual
                                val currentLoc = Location("").apply {
                                    latitude = location!!.latitude
                                    longitude = location!!.longitude
                                }
                                // Añade el punto inicial a la ruta
                                pathPoints.add(location!!)
                                // Envía la ubicación inicial al servidor
                                compartirUbicacionAWS(location!!.latitude, location!!.longitude, deviceId)
                                // Establece la última ubicación añadida
                                lastAddedLocation = currentLoc
                            } else { // Si se detiene el seguimiento
                                // Resetea la última ubicación para el próximo inicio
                                lastAddedLocation = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth() // Botón ocupa todo el ancho
                    ) {
                        // Texto dinámico según el estado: "Iniciar" o "Detener"
                        Text(if (isTracking) "Detener seguimiento" else "Iniciar seguimiento")
                    }

                    // Muestra un mensaje si el seguimiento está activo
                    if (isTracking) {
                        Text(
                            "Seguimiento activo",
                            style = MaterialTheme.typography.bodyMedium, // Estilo de texto mediano
                            modifier = Modifier.padding(top = 8.dp) // Padding superior de 8dp
                        )
                    }
                }
            } else {
                // Pantalla de carga si no se ha obtenido ubicación aún
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Text("Obteniendo ubicación...")
                }
            }
        }
    }
}

/**
 * Función para iniciar actualizaciones de ubicación en segundo plano.
 * @param fusedLocationClient: Cliente de ubicación fusionada.
 * @param callback: Función que se llama cada vez que hay una nueva ubicación, recibe el objeto Location.
 */
fun startLocationUpdates(
    fusedLocationProviderClient: FusedLocationProviderClient,
    callback: (Location) -> Unit
) {
    // Crea una solicitud de ubicación con configuraciones específicas
    val locationRequest = LocationRequest.create().apply {
        interval = 3000 // Intervalo normal de actualizaciones: cada 3 segundos
        fastestInterval = 1000 // Intervalo más rápido posible: cada 1 segundo
        priority = LocationRequest.PRIORITY_HIGH_ACCURACY // Prioridad alta para usar GPS y mayor precisión
    }

    // Callback personalizado para manejar resultados de ubicación
    val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            // Toma la última ubicación disponible del resultado
            locationResult.lastLocation?.let { location ->
                // Llama a la función proporcionada para procesar la ubicación
                callback(location)
            }
        }
    }

    try {
        // Solicita actualizaciones de ubicación usando la solicitud y callback
        fusedLocationProviderClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            null // Looper nulo para usar el hilo principal
        )
    } catch (e: SecurityException) {
        // Captura errores de seguridad (ej. sin permiso) e imprime en consola para depuración
        e.printStackTrace()
    }
}

/**
 * Función para enviar la ubicación actual al servidor AWS vía HTTP POST.
 * Se ejecuta en un hilo de fondo para no bloquear la UI.
 * @param lat: Latitud de la ubicación.
 * @param lng: Longitud de la ubicación.
 * @param deviceId: ID único del dispositivo.
 */
fun compartirUbicacionAWS(lat: Double, lng: Double, deviceId: String) {
    // Crea un cliente HTTP para hacer peticiones
    val client = OkHttpClient()
    // URL del endpoint en el servidor AWS (nota: en producción, usa HTTPS)
    val url = "http://18.222.185.150/ubicacion"

    // Crea un objeto JSON para formatear los datos a enviar
    val json = JSONObject()
    json.put("lat", lat) // Añade latitud
    json.put("lng", lng) // Añade longitud
    json.put("deviceId", deviceId) // Añade ID del dispositivo

    // Convierte el JSON a cuerpo de petición con tipo application/json
    val body = json.toString().toRequestBody("application/json".toMediaType())

    // Lanza una corutina en el dispatcher IO (para operaciones de red/input-output)
    CoroutineScope(Dispatchers.IO).launch {
        try {
            // Crea y ejecuta la petición POST
            client.newCall(
                Request.Builder()
                    .url(url) // Establece la URL
                    .post(body) // Método POST con el cuerpo JSON
                    .build() // Construye la petición
            ).execute().use { response -> // Ejecuta y usa el recurso (cierra automáticamente)
                // Imprime el código de respuesta en consola (ej. 200 para éxito)
                println("Respuesta AWS: ${response.code}")
            }
        } catch (e: Exception) {
            // Captura cualquier error (ej. red, servidor) e imprime en consola
            e.printStackTrace()
        }
    }
}