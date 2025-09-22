// Importamos las librerías necesarias
const express = require("express");       // Framework para manejar rutas HTTP
const bodyParser = require("body-parser");// Middleware para procesar JSON en peticiones
const http = require("http");             // Módulo nativo para crear servidor HTTP
const { Server } = require("socket.io");  // Socket.IO para comunicación en tiempo real

// Inicializamos Express y el servidor HTTP
const app = express();
const server = http.createServer(app);

// Creamos una instancia de Socket.IO sobre el servidor HTTP
const io = new Server(server);

// Middleware para que Express entienda JSON en el body
app.use(bodyParser.json());

// Objeto que almacenará los recorridos de cada dispositivo (deviceId → lista de puntos)
let devicePaths = {}; 

// ==========================
// RUTA POST: /ubicacion
// ==========================
// Esta ruta recibe la ubicación enviada desde la app Android
// y la transmite en tiempo real a todos los clientes conectados.
app.post("/ubicacion", (req, res) => {
    const { lat, lng, deviceId } = req.body; // Extraemos parámetros del body
    if (lat && lng && deviceId) {
        // Creamos un nuevo punto con lat, lng y fecha actual
        const newPoint = { lat, lng, fecha: new Date().toISOString() };

        // Si el dispositivo aún no tiene recorrido, lo inicializamos
        if (!devicePaths[deviceId]) {
            devicePaths[deviceId] = [];
        }

        // Guardamos el nuevo punto en el historial del dispositivo
        devicePaths[deviceId].push(newPoint);

        // Mostramos en consola
        console.log(`Nueva ubicación para deviceId ${deviceId}:`, newPoint);

        // Emitimos a todos los clientes que hay un nuevo punto
        io.emit("newLocation", { deviceId, point: newPoint });

        // Respondemos al cliente Android
        res.json({ mensaje: "Ubicación recibida correctamente" });
    } else {
        // Si faltan parámetros, devolvemos error
        res.status(400).json({ error: "Faltan parámetros lat, lng o deviceId" });
    }
});

// ==========================
// RUTA GET: /
// ==========================
// Devuelve una página web con Google Maps y Socket.IO
// donde se dibujan en tiempo real las ubicaciones de múltiples dispositivos.
app.get("/", (req, res) => {
    res.send(`
        <html>
            <head>
                <title>Recorrido en tiempo real - Múltiples dispositivos</title>
                <style>
                    #map { height: 600px; width: 100%; }
                    #info { margin-bottom: 10px; }
                </style>
            </head>
            <body>
                <div id="info">
                    <h2>Recorridos actuales</h2>
                </div>
                <div id="map"></div>
                <!-- Cargamos Socket.IO -->
                <script src="/socket.io/socket.io.js"></script>
                <!-- Cargamos Google Maps API -->
                <script src="https://maps.googleapis.com/maps/api/js?key=AIzaSyD6Gb-DUL7lYfrYpD_pah96-vxdhGj1PZE"></script>
                <script>
                    let map;                 // Mapa de Google
                    let circles = {};        // Almacena los puntos de cada dispositivo
                    let markers = {};        // Almacena los marcadores (última ubicación)

                    // Colores para diferenciar dispositivos
                    const colors = ['#FF0000', '#00FF00', '#0000FF', '#FFA500', '#800080'];

                    // Inicializa el mapa con las rutas actuales
                    function initMap(initialPaths = {}) {
                        map = new google.maps.Map(document.getElementById("map"), {
                            zoom: 15,
                            center: Object.values(initialPaths).flat().length 
                                ? { 
                                    lat: Object.values(initialPaths).flat().slice(-1)[0].lat, 
                                    lng: Object.values(initialPaths).flat().slice(-1)[0].lng 
                                  }
                                : { lat: -13.5223828, lng: -71.9529381 } // Centro por defecto (Cusco)
                        });

                        // Dibujamos los recorridos ya guardados
                        Object.keys(initialPaths).forEach((deviceId, index) => {
                            circles[deviceId] = [];
                            initialPaths[deviceId].forEach((pos) => {
                                const circle = new google.maps.Circle({
                                    center: { lat: pos.lat, lng: pos.lng },
                                    radius: 2,
                                    strokeColor: colors[index % colors.length],
                                    strokeOpacity: 1,
                                    strokeWeight: 2,
                                    fillColor: colors[index % colors.length],
                                    fillOpacity: 1,
                                    map: map
                                });
                                circles[deviceId].push(circle);
                            });

                            // Marcador en la última ubicación del dispositivo
                            markers[deviceId] = new google.maps.Marker({
                                position: { 
                                    lat: initialPaths[deviceId].slice(-1)[0].lat, 
                                    lng: initialPaths[deviceId].slice(-1)[0].lng 
                                },
                                map: map,
                                title: 'Dispositivo ' + deviceId,
                                icon: {
                                    path: google.maps.SymbolPath.CIRCLE,
                                    scale: 6,
                                    fillColor: colors[index % colors.length],
                                    fillOpacity: 1,
                                    strokeWeight: 0
                                }
                            });
                        });
                    }

                    // Conectamos al servidor de sockets
                    const socket = io();

                    socket.on('connect', () => {
                        console.log('Conectado al servidor en tiempo real');
                        socket.emit('getInitialPaths'); // Pedimos rutas existentes
                    });

                    // Cuando recibimos las rutas iniciales
                    socket.on('initialPaths', (initialPaths) => {
                        initMap(initialPaths);
                    });

                    // Cuando llega una nueva ubicación
                    socket.on('newLocation', ({ deviceId, point }) => {
                        if (!circles[deviceId]) {
                            // Si es un dispositivo nuevo, inicializamos estructuras
                            circles[deviceId] = [];
                            const index = Object.keys(circles).length;
                            markers[deviceId] = new google.maps.Marker({
                                position: { lat: point.lat, lng: point.lng },
                                map: map,
                                title: 'Dispositivo ' + deviceId,
                                icon: null // Ícono por defecto
                            });
                        }

                        // Dibujamos el punto en el mapa
                        const circle = new google.maps.Circle({
                            center: { lat: point.lat, lng: point.lng },
                            radius: 2,
                            strokeColor: colors[Object.keys(circles).indexOf(deviceId) % colors.length],
                            strokeOpacity: 1,
                            strokeWeight: 2,
                            fillColor: colors[Object.keys(circles).indexOf(deviceId) % colors.length],
                            fillOpacity: 1,
                            map: map
                        });
                        circles[deviceId].push(circle);

                        // Movemos el marcador a la nueva posición
                        markers[deviceId].setPosition({ lat: point.lat, lng: point.lng });
                        map.setCenter({ lat: point.lat, lng: point.lng });
                    });

                    // Inicializamos mapa si aún no existe
                    window.onload = () => {
                        if (!map) initMap();
                    };
                </script>
            </body>
        </html>
    `);
});

// ==========================
// SOCKET.IO
// ==========================
// Cuando un cliente se conecta, se le envían las rutas iniciales
io.on("connection", (socket) => {
    console.log("Nuevo cliente conectado");
    socket.emit("initialPaths", devicePaths);

    socket.on("disconnect", () => {
        console.log("Cliente desconectado");
    });
});

// ==========================
// INICIO DEL SERVIDOR
// ==========================
// Arranca el servidor en el puerto 80, accesible desde cualquier IP (0.0.0.0)
server.listen(80, "0.0.0.0", () => {
    console.log("Servidor corriendo en http://0.0.0.0:80 con Socket.IO");
});
