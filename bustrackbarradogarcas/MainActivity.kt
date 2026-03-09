package com.example.bustrackbarradogarcas

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.example.bustrackbarradogarcas.data.BusApi
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.model.*
import com.google.gson.JsonObject
import com.google.maps.android.compose.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import androidx.compose.ui.graphics.Color
import com.google.android.gms.maps.CameraUpdateFactory
import kotlinx.coroutines.launch
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.example.bustrackbarradogarcas.data.LoginBody
import okhttp3.OkHttpClient
import okhttp3.Interceptor
import retrofit2.HttpException
import androidx.compose.foundation.background
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.example.bustrackbarradogarcas.data.BusPositionBody



class MainActivity : ComponentActivity() {
    @RequiresApi(Build.VERSION_CODES.O)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppNav() }
    }
}

//@RequiresApi(Build.VERSION_CODES.O)
//@Composable
//private fun App() {
//    MaterialTheme {
//        Surface(modifier = Modifier.fillMaxSize()) {
//            MapScreen()
//        }
//    }
//}

@Composable
fun DriverScreen(navController: NavController) {
    val context = LocalContext.current
    val auth = remember { AuthStore(context) }

    var selectedRouteId by remember { mutableStateOf(0) }
    var journeyStarted by remember { mutableStateOf(false) }
    var currentStopIndex by remember { mutableStateOf(0) }

    val route1 = remember { generateSampleRoute() }
    val route2 = remember { generateSampleRoute() }
    val currentRoute = if (selectedRouteId == 1) route1 else route2

    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Motorista - Selecione a Rota",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp)
        )

        Row(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(12.dp)
        ) {
            Button(onClick = {
                auth.logout()
                navController.navigate("login") {
                    popUpTo(0) { inclusive = true }
                }
            }) {
                Text("Voltar")
            }
        }

        Button(onClick = { selectedRouteId = 1 }) { Text("Selecionar Linha 01 (Barra Centro)") }
        Button(onClick = { selectedRouteId = 2 }) { Text("Selecionar Linha 02 (Pontal - Barra)") }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                journeyStarted = true
                currentStopIndex = 0
                navController.navigate("driver_map/$selectedRouteId")
            },
            enabled = selectedRouteId != 0
        ) {
            Text("Iniciar Percurso")
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (journeyStarted && currentStopIndex < currentRoute.size) {
            val stop = currentRoute[currentStopIndex]
            Text("Próxima Parada: ${stop.name} às ${stop.time}")

            Button(onClick = {
                if (currentStopIndex < currentRoute.size - 1) currentStopIndex++
            }) {
                Text("Avançar para próxima parada")
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun AppNav() {
    val context = LocalContext.current
    val auth = remember { AuthStore(context) }

    val navController = rememberNavController()
    val start = if (auth.isLoggedIn() && !auth.isDriver()) "map" else "login"

    NavHost(
        navController = navController,
        startDestination = start
    ) {
        composable("login") {
            LoginScreen(
                navController = navController,
                onSuccess = {
                    navController.navigate("map") {
                        popUpTo("login") { inclusive = true }
                    }
                }
            )
        }

        composable("map") {
            val context = LocalContext.current
            val auth = remember { AuthStore(context) }

            MapScreen(
                onLogout = {
                    auth.logout()
                    navController.navigate("login") {
                        popUpTo("map") { inclusive = true }
                    }
                }
            )
        }

        composable("driver_login") {
            DriverLoginScreen(navController = navController)
        }

        composable("driver_screen"){
            DriverScreen(navController = navController)
        }

        composable("driver_map/{routeId}") { backStackEntry ->
            val routeId = backStackEntry.arguments?.getString("routeId")?.toIntOrNull() ?: 1
            DriverMapScreen(
                routeId = routeId,
                onBack = { navController.popBackStack() },
                onFinish = {
                    // volta para a tela de seleção do motorista
                    navController.popBackStack("driver_screen", inclusive = false)
                }
            )
        }
    }
}



@Composable
fun LoginScreen(navController: NavController, onSuccess: () -> Unit) {
    val context = LocalContext.current
    val auth = remember { AuthStore(context) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    // Retrofit só para o login (não precisa do interceptor aqui)
    val retrofit = remember {
        Retrofit.Builder()
            .baseUrl("http://10.0.2.2:8000/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    val api = remember { retrofit.create(BusApi::class.java) }

    val activity = context as Activity

    val gso = remember {
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .build()
    }

    val googleClient = remember { GoogleSignIn.getClient(activity, gso) }

    val googleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        try {
            val data = result.data
            if (data == null) {
                error = "Falha ao iniciar o login do Google (sem retorno do Google)."
                return@rememberLauncherForActivityResult
            }

            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            val account = task.getResult(ApiException::class.java)

            val email = account.email ?: ""
            if (email.isNotBlank()) {
                scope.launch {
                    try {
                        val res = api.login(LoginBody("google_user", "google_pass"))
                        auth.saveToken(res.token)
                        auth.saveUserEmail(email)
                        onSuccess()
                    } catch (_: Exception) {
                        error = "Erro ao autenticar com o servidor."
                    } finally {
                        loading = false
                    }
                }
            } else {
                error = "Não foi possível obter o e-mail da conta Google."
            }
        } catch (e: ApiException) {
            // Aqui aparece o motivo real (ex: 10, 7, 12500, etc.)
            error = "Falha Google Sign-In (código ${e.statusCode})."
        } catch (e: Exception) {
            error = "Falha ao entrar com Google: ${e.javaClass.simpleName}"
        } finally {
            loading = false
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Acesso", style = MaterialTheme.typography.titleLarge)

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Usuário") },
                    singleLine = true,
                    enabled = !loading
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Senha") },
                    singleLine = true,
                    enabled = !loading,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )

                if (error != null) {
                    Text(error!!, color = Color(0xFFC62828))
                }

                Button(
                    onClick = {
                        if (loading) return@Button
                        error = null
                        loading = true

                        scope.launch {
                            try {
                                val res = api.login(LoginBody(username.trim(), password))
                                auth.saveToken(res.token)
                                onSuccess()
                            } catch (_: Exception) {
                                error = "Usuário ou senha inválidos"
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) {
                    Text(if (loading) "Entrando..." else "Entrar")
                }

                OutlinedButton(
                    onClick = {
                        if (loading) return@OutlinedButton
                        error = null
                        loading = true
                        googleLauncher.launch(googleClient.signInIntent)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) {
                    Text("Entrar com Google")
                }

                Button(
                    onClick = { navController.navigate("driver_login") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) {
                    Text("Entrar como Motorista")
                }
                Text("Login demo: aluno / 1234", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun MapScreen(onLogout: () -> Unit) {
    val context = LocalContext.current

    // Ponto padrão caso ainda não tenha rota/ônibus/localização
    val fallback = LatLng(-15.88, -52.30)

    // Estado do marcador do aluno (só aparece quando houver localização válida)
    val userState = remember { MarkerState(position = fallback) }
    var hasUserFix by remember { mutableStateOf(false) }

    // Retrofit para acessar o backend local (PC via 10.0.2.2 no emulador)
    val auth = remember { AuthStore(context) }

    val okHttp = remember {
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val token = auth.getToken()
                val req = if (!token.isNullOrBlank()) {
                    chain.request().newBuilder()
                        .addHeader("Authorization", "Bearer $token")
                        .build()
                } else chain.request()
                chain.proceed(req)
            })
            .build()
    }

    val retrofit = remember {
        Retrofit.Builder()
            .baseUrl("http://10.0.2.2:8001/")
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    val api = remember { retrofit.create(BusApi::class.java) }

    // Controle da câmera do mapa
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(fallback, 15f)
    }

    // Centraliza no aluno uma vez (quando existe lastLocation)
    FollowUserOnce(cameraPositionState)

    // Rotas carregadas do backend
    var route1 by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var route2 by remember { mutableStateOf<List<LatLng>>(emptyList()) }

    // Busca as rotas e centraliza a câmera na primeira coordenada disponível
    LaunchedEffect(Unit) {
        try {
            val r1 = loadGeoJsonFromAssets(context, "routes/route1.geojson")
            val r2 = loadGeoJsonFromAssets(context, "routes/route2.geojson")

            route1 = extractRoutePoints(r1)
            route2 = extractRoutePoints(r2)

            val first = (route1.firstOrNull() ?: route2.firstOrNull())
            if (first != null) {
                cameraPositionState.position = CameraPosition.fromLatLngZoom(first, 15f)
            }
        } catch (_: Exception) { }
    }
    // Estado (posição) dos ônibus
    val bus1State = remember { MarkerState(position = fallback) }
    val bus2State = remember { MarkerState(position = fallback) }

    val scope = rememberCoroutineScope()

    // Atualiza a localização do aluno a cada 2 segundos (com checagem de permissão)
    LaunchedEffect(Unit) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val hasPermission =
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!hasPermission) return@LaunchedEffect

        while (true) {
            try {
                val loc = client.lastLocation.await()
                if (loc != null) {
                    userState.position = LatLng(loc.latitude, loc.longitude)
                    hasUserFix = true
                }
            } catch (_: Exception) { }

            delay(2000)
        }
    }

    var backendOnline by remember { mutableStateOf(true) }
    var lastUpdateText by remember { mutableStateOf("--:--") }
    // Atualiza as posições dos ônibus a cada 1 segundo
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val list = api.getBusesPositions()
                backendOnline = true

                val now = java.time.LocalTime.now()
                lastUpdateText = "%02d:%02d".format(now.hour, now.minute)

                list.forEach { p ->
                    val ll = LatLng(p.lat, p.lon)
                    when (p.busId) {
                        1 -> bus1State.position = ll
                        2 -> bus2State.position = ll
                    }
                }
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    onLogout()
                    return@LaunchedEffect
                }
                backendOnline = false
            } catch (_: Exception) {
                backendOnline = false
            }

            delay(1000)
        }
    }

    // Linha selecionada no topo (1 ou 2)
    var selectedRouteId by remember { mutableIntStateOf(1) }

    var infoExpanded by remember { mutableStateOf(false) }

    val selectedRoute = if (selectedRouteId == 1) route1 else route2
    val selectedBusState = if (selectedRouteId == 1) bus1State else bus2State
    val lineName = if (selectedRouteId == 1) "Arroz (Barra do Garças)" else "Pequi (Barra - Pontal)"

    // Posição do aluno (ou fallback caso ainda não tenha fix)
    val userPos = if (hasUserFix) userState.position else fallback

    // Posição do ônibus selecionado
    val busPos = selectedBusState.position

    // Distância do aluno até o ônibus selecionado
    val distToBusText = remember(userPos, busPos) {
        formatMeters(distanceMeters(userPos, busPos))
    }

    // Índices das paradas geradas automaticamente para a rota selecionada
    val stopIndexes = remember(selectedRoute) { stopIndexesFromRoute(selectedRoute) }

    // Parada selecionada (por padrão pega a primeira parada disponível)
    var selectedStopIndex by remember(selectedRouteId, stopIndexes) {
        mutableIntStateOf(stopIndexes.firstOrNull() ?: 0)
    }

    // Tempo total da simulação (usado para ETA)
    val totalMs = if (selectedRouteId == 1) 60 * 60 * 1000L else 2 * 60 * 60 * 1000L
    val steps = (selectedRoute.size - 1).coerceAtLeast(1)
    val delayPerStep = totalMs / steps

    // Índice aproximado do ônibus dentro da rota (ponto mais próximo)
    val currentIndex = remember(selectedRoute, selectedBusState.position) {
        if (selectedRoute.size < 2) 0 else nearestRouteIndex(selectedRoute, selectedBusState.position)
    }

    // Garante que o índice da parada selecionada está dentro do limite da rota
    val targetStopIndex = selectedStopIndex.coerceIn(0, selectedRoute.lastIndex.coerceAtLeast(0))

    // Coordenada da parada selecionada (ou fallback se não existir)
    val stopPos = selectedRoute.getOrNull(targetStopIndex) ?: fallback

    // Distância do aluno até a parada selecionada
    val distToStopText = remember(userPos, stopPos) {
        formatMeters(distanceMeters(userPos, stopPos))
    }

    // Nome da parada selecionada (Parada 1, Parada 2, etc.)
    val targetStopLabel = remember(targetStopIndex, stopIndexes) {
        val pos = stopIndexes.indexOf(targetStopIndex)
        if (pos >= 0) "Parada ${pos + 1}" else "Parada"
    }

    // ETA até a parada selecionada (baseado em “passos” restantes)
    val etaToTargetStopMs = remember(currentIndex, targetStopIndex, delayPerStep) {
        val remaining = (targetStopIndex - currentIndex).coerceAtLeast(0)
        remaining * delayPerStep
    }
    val etaTargetText = remember(etaToTargetStopMs) { formatEta(etaToTargetStopMs) }

    // ETA até o final da rota
    val etaToFinalMs = remember(currentIndex, steps, delayPerStep) {
        val remainingSteps = (steps - currentIndex).coerceAtLeast(0)
        remainingSteps * delayPerStep
    }
    val etaFinalText = remember(etaToFinalMs) { formatEta(etaToFinalMs) }

    Box(modifier = Modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            properties = MapProperties(isMyLocationEnabled = true),
            uiSettings = MapUiSettings(myLocationButtonEnabled = true)
        ) {
            // Rota 1 + paradas
            if (route1.isNotEmpty()) {
                Polyline(points = route1, width = 10f, color = Color(0xFF1E88E5))
                route1Stops(route1).forEachIndexed { i, p ->
                    Marker(
                        state = rememberMarkerState(position = p),
                        title = "Parada ${i + 1}",
                        icon = stopIcon(),
                        onClick = {
                            selectedRouteId = 1
                            val idxs = stopIndexesFromRoute(route1)
                            if (i in idxs.indices) selectedStopIndex = idxs[i]
                            scope.launch {
                                cameraPositionState.animate(
                                    update = CameraUpdateFactory.newLatLngZoom(p, 16f),
                                    durationMs = 600
                                )
                            }
                            true
                        }
                    )
                }
            }

            // Rota 2 + paradas
            if (route2.isNotEmpty()) {
                Polyline(points = route2, width = 10f, color = Color(0xFFD32F2F), zIndex = 1f)
                route2Stops(route2).forEachIndexed { i, p ->
                    Marker(
                        state = rememberMarkerState(position = p),
                        title = "Parada ${i + 1}",
                        icon = stopIcon(),
                        onClick = {
                            selectedRouteId = 2
                            val idxs = stopIndexesFromRoute(route2)
                            if (i in idxs.indices) selectedStopIndex = idxs[i]
                            scope.launch {
                                cameraPositionState.animate(
                                    update = CameraUpdateFactory.newLatLngZoom(p, 16f),
                                    durationMs = 600
                                )
                            }
                            true
                        }
                    )
                }
            }

            // Marcador do aluno (só depois que houver localização válida)
            if (hasUserFix) {
                Marker(
                    state = userState,
                    title = "Você (Aluno)",
                    snippet = "Localização atual",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
                )
            }

            // Marcadores dos ônibus
            Marker(state = bus1State, title = "Ônibus 01", snippet = "Linha 01", icon = busIcon3(LocalContext.current))
            Marker(state = bus2State, title = "Ônibus 02", snippet = "Linha 02 (intermunicipal)", icon = busIcon4(LocalContext.current))
        }

        HelpLegendButton(
            selectedRouteId = selectedRouteId,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        )


        // UI superior: seletor de linha + card de informações
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 45.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onLogout,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant, // parecido com Card padrão
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Text("Sair")
                }
            }

            Spacer(Modifier.height(6.dp))

            LineSelector(
                selectedRouteId = selectedRouteId,
                onSelect = { routeId ->
                    selectedRouteId = routeId
                    infoExpanded = true

                    val target = if (routeId == 1) bus1State.position else bus2State.position
                    scope.launch {
                        cameraPositionState.animate(
                            update = CameraUpdateFactory.newLatLngZoom(target, 16f),
                            durationMs = 700
                        )
                    }
                }
            )

            Spacer(Modifier.height(8.dp))

            Card {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusText = if (backendOnline) "Backend: Online" else "Backend: Offline"
                    val statusColor = if (backendOnline) Color(0xFF2E7D32) else Color(0xFFC62828)

                    Text(statusText, color = statusColor, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(10.dp))
                    Text("Atualizado: $lastUpdateText", style = MaterialTheme.typography.bodyMedium)
                }
            }

            Spacer(Modifier.height(8.dp))

            ExpandableStopsCard(
                expanded = infoExpanded,
                onToggle = { infoExpanded = !infoExpanded },
                lineName = lineName,
                nextStop = targetStopLabel,
                etaNext = etaTargetText,
                etaFinal = etaFinalText,
                distToStop = distToStopText,
                distToBus = distToBusText
            )
        }
    }
}

@Composable
fun DriverMapScreen(routeId: Int, onBack: () -> Unit, onFinish: () -> Unit) {
    val context = LocalContext.current
    val fallback = LatLng(-15.88, -52.30)

    val route1 = remember { extractRoutePoints(loadGeoJsonFromAssets(context, "routes/route1.geojson")) }
    val route2 = remember { extractRoutePoints(loadGeoJsonFromAssets(context, "routes/route2.geojson")) }
    val selectedRoute = if (routeId == 1) route1 else route2

    val totalMs = if (routeId == 1) 60 * 60 * 1000L else 2 * 60 * 60 * 1000L
    val steps = (selectedRoute.size - 1).coerceAtLeast(1)
    val delayPerStep = totalMs / steps

    val stopIdx = remember(selectedRoute) { stopIndexesFromRoute(selectedRoute) }
    val stops = remember(selectedRoute, stopIdx) { stopIdx.mapNotNull { selectedRoute.getOrNull(it) } }

    val auth = remember { AuthStore(context) }


    val okHttp = remember {
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val token = auth.getToken()
                val req = if (!token.isNullOrBlank()) {
                    chain.request().newBuilder()
                        .addHeader("Authorization", "Bearer $token")
                        .build()
                } else chain.request()
                chain.proceed(req)
            })
            .build()
    }

    val retrofit = remember {
        Retrofit.Builder()
            .baseUrl("http://10.0.2.2:8000/")
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    val api = remember { retrofit.create(BusApi::class.java) }

    // Cliente do novo servidor (porta 8001) — envia posição para o aluno consultar
    val positionOkHttp = remember {
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request().newBuilder()
                    .addHeader("Authorization", "Bearer position_server_secret")
                    .build()
                chain.proceed(req)
            })
            .build()
    }
    val positionRetrofit = remember {
        Retrofit.Builder()
            .baseUrl("http://10.0.2.2:8001/")
            .client(positionOkHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    val positionApi = remember { positionRetrofit.create(BusApi::class.java) }

    val driverState = remember { MarkerState(position = fallback) }
    var trackingEnabled by remember { mutableStateOf(true) }

    LaunchedEffect(routeId, trackingEnabled) {
        if (!trackingEnabled) return@LaunchedEffect

        while (trackingEnabled) {
            try {
                val list = api.getBusesPositions()
                val bus = list.firstOrNull { it.routeId == routeId }
                if (bus != null) {
                    driverState.position = LatLng(bus.lat, bus.lon)

                    try {
                        positionApi.sendDriverPosition(
                            BusPositionBody(
                                busId = bus.busId,
                                routeId = bus.routeId,
                                lat = bus.lat,
                                lon = bus.lon
                            )
                        )
                    } catch (_: Exception) { }

                }
            } catch (_: Exception) { }

            delay(1000)
        }
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(selectedRoute.firstOrNull() ?: fallback, 15f)
    }

    val currentIndex = remember(selectedRoute, driverState.position) {
        if (selectedRoute.size < 2) 0 else nearestRouteIndex(selectedRoute, driverState.position)
    }

    val nextStopIndex = remember(currentIndex, stopIdx) {
        stopIdx.firstOrNull { it > currentIndex } ?: (stopIdx.firstOrNull() ?: 0)
    }

    val nextStopLabel = remember(nextStopIndex, stopIdx) {
        val pos = stopIdx.indexOf(nextStopIndex)
        if (pos >= 0) "Parada ${pos + 1}" else "Parada"
    }

    val etaToNextStopMs = remember(currentIndex, nextStopIndex, delayPerStep) {
        val remaining = (nextStopIndex - currentIndex).coerceAtLeast(0)
        remaining * delayPerStep
    }
    val etaNextText = remember(etaToNextStopMs) { formatEta(etaToNextStopMs) }

    Box(Modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState
        ) {
            if (selectedRoute.isNotEmpty()) {
                val color = if (routeId == 1) Color(0xFF1E88E5) else Color(0xFFD32F2F)
                Polyline(points = selectedRoute, width = 10f, color = color)
            }

            stops.forEachIndexed { i, p ->
                Marker(
                    state = rememberMarkerState(position = p),
                    title = "Parada ${i + 1}",
                    icon = stopIcon()
                )
            }

            Marker(
                state = driverState,
                title = "Motorista",
                snippet = if (routeId == 1) "Linha 01" else "Linha 02",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
            )
        }

        Button(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) { Text("Voltar") }

        Button(
            onClick = {
                trackingEnabled = false
                onFinish()
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
        ) {
            Text("Finalizar")
        }

        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    text = if (routeId == 1) "Motorista — Linha 01" else "Motorista — Linha 02",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(6.dp))
                Text("Próxima parada: $nextStopLabel", style = MaterialTheme.typography.bodyLarge)
                Text("Tempo estimado até a próxima parada: $etaNextText", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun LineSelector(selectedRouteId: Int, onSelect: (Int) -> Unit) {
    Card {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val is1 = selectedRouteId == 1
            val is2 = selectedRouteId == 2

            Button(
                onClick = { onSelect(1) },
                enabled = !is1
            ) { Text("Linha 01") }

            Button(
                onClick = { onSelect(2) },
                enabled = !is2
            ) { Text("Linha 02") }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .padding(end = 8.dp)
        ) {
            // quadradinho colorido
        }
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(color, shape = MaterialTheme.shapes.small)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}


@SuppressLint("MissingPermission")
@Composable
private fun FollowUserOnce(cameraPositionState: CameraPositionState) {
    val context = LocalContext.current

    // Centraliza a câmera na última localização conhecida do aparelho uma única vez
    LaunchedEffect(Unit) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val loc = client.lastLocation.await()
        if (loc != null) {
            val user = LatLng(loc.latitude, loc.longitude)
            cameraPositionState.position = CameraPosition.fromLatLngZoom(user, 16f)
        }
    }
}

private fun formatEta(ms: Long): String {
    // Converte milissegundos para "MM:SS"
    val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(ms)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

private fun nearestRouteIndex(route: List<LatLng>, pos: LatLng): Int {
    // Retorna o índice do ponto da rota mais próximo da posição atual do ônibus
    if (route.isEmpty()) return 0
    var bestIdx = 0
    var best = Double.MAX_VALUE

    for (i in route.indices) {
        // Métrica simples (rápida) para proximidade: soma das diferenças de lat/lon
        val d = abs(route[i].latitude - pos.latitude) + abs(route[i].longitude - pos.longitude)
        if (d < best) {
            best = d
            bestIdx = i
        }
    }
    return bestIdx
}

private fun extractRoutePoints(routeObj: JsonObject?): List<LatLng> {
    // Extrai os pontos (LatLng) de um GeoJSON com FeatureCollection
    if (routeObj == null) return emptyList()

    val features = routeObj.getAsJsonArray("features") ?: return emptyList()
    if (features.size() == 0) return emptyList()

    // Pega a geometria do primeiro feature (suficiente para uma rota por arquivo)
    val geom = features[0].asJsonObject.getAsJsonObject("geometry") ?: return emptyList()
    val type = geom.get("type")?.asString ?: return emptyList()

    return when (type) {
        // Caso: "LineString" -> lista simples de coordenadas
        "LineString" -> {
            val coords = geom.getAsJsonArray("coordinates") ?: return emptyList()
            coords.mapNotNull { el ->
                val arr = el.asJsonArray
                // GeoJSON vem como [lon, lat]
                if (arr.size() >= 2) LatLng(arr[1].asDouble, arr[0].asDouble) else null
            }
        }

        // Caso: "MultiLineString" -> várias linhas; aqui usamos a primeira
        "MultiLineString" -> {
            val lines = geom.getAsJsonArray("coordinates") ?: return emptyList()
            if (lines.size() == 0) return emptyList()

            val firstLine = lines[0].asJsonArray
            firstLine.mapNotNull { el ->
                val arr = el.asJsonArray
                if (arr.size() >= 2) LatLng(arr[1].asDouble, arr[0].asDouble) else null
            }
        }

        else -> emptyList()
    }
}

// Funções de conveniência para gerar paradas de cada rota (mesma lógica)
private fun route1Stops(route: List<LatLng>): List<LatLng> = buildStops(route)
private fun route2Stops(route: List<LatLng>): List<LatLng> = buildStops(route)

private fun buildStops(route: List<LatLng>): List<LatLng> {
    // Gera 5 paradas distribuídas pela rota (início, 1/4, 1/2, 3/4, fim)
    if (route.isEmpty()) return emptyList()
    if (route.size < 6) return listOf(route.first(), route.last())

    val idxs = listOf(
        0,
        route.size / 4,
        route.size / 2,
        (route.size * 3) / 4,
        route.lastIndex
    ).distinct().sorted()

    return idxs.map { route[it] }
}

private fun stopIcon(): BitmapDescriptor =
    // Ícone padrão laranja para paradas
    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)

private fun busIcon1(): BitmapDescriptor =
    // Ícone padrão azul para o ônibus 01
    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
private fun busIcon3(context: Context) = busIconFromEmoji(context, "🚌")
private fun busIcon4(context: Context) = busIconFromEmoji(context, "\uD83D\uDE8E")
private fun busIcon2(): BitmapDescriptor =
    // Ícone padrão vermelho para o ônibus 02
    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)

private fun stopIndexesFromRoute(route: List<LatLng>): List<Int> {
    // Retorna os índices das paradas dentro da lista de pontos da rota
    if (route.isEmpty()) return emptyList()
    if (route.size < 6) return listOf(0, route.lastIndex)

    return listOf(
        0,
        route.size / 4,
        route.size / 2,
        (route.size * 3) / 4,
        route.lastIndex
    ).distinct().sorted()
}

private fun distanceMeters(a: LatLng, b: LatLng): Double {
    // Calcula distância real (metros) usando util do Android
    val results = FloatArray(1)
    android.location.Location.distanceBetween(
        a.latitude, a.longitude,
        b.latitude, b.longitude,
        results
    )
    return results[0].toDouble()
}

private fun formatMeters(m: Double): String {
    // Formata a distância em metros ou quilômetros
    return if (m >= 1000) "%.1f km".format(m / 1000.0) else "%.0f m".format(m)
}

private fun loadGeoJsonFromAssets(context: android.content.Context, path: String): JsonObject {
    val json = context.assets.open(path).bufferedReader().use { it.readText() }
    return com.google.gson.JsonParser.parseString(json).asJsonObject
}

@Composable
private fun HelpLegendButton(
    selectedRouteId: Int,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }

    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Text("?", style = MaterialTheme.typography.titleLarge)
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text("Fechar") }
            },
            title = { Text("Legenda do mapa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val lineText =
                        if (selectedRouteId == 1) "Linha selecionada: 01 (Arroz)" else "Linha selecionada: 02 (Pequi)"
                    Text(lineText)

                    LegendItem(Color(0xFF1E88E5), "Rota/Linha 01")
                    LegendItem(Color(0xFFD32F2F), "Rota/Linha 02")
                    LegendItem(Color(0xFF2E7D32), "Você (Aluno)")
                    LegendItem(Color(0xFFFF9800), "Paradas")
                }
            }
        )
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(color, shape = MaterialTheme.shapes.small)
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ExpandableStopsCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    lineName: String,
    nextStop: String,
    etaNext: String,
    etaFinal: String,
    distToStop: String,
    distToBus: String
) {
    Card(onClick = onToggle) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(lineName, style = MaterialTheme.typography.titleMedium)
                Text(if (expanded) "Ocultar" else "Detalhes", style = MaterialTheme.typography.bodyMedium)
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text("Parada selecionada: $nextStop", style = MaterialTheme.typography.bodyLarge)
                Text("Tempo até a parada: $etaNext", style = MaterialTheme.typography.bodyLarge)
                Text("Distância até a parada: $distToStop", style = MaterialTheme.typography.bodyLarge)

                Spacer(Modifier.height(6.dp))

                Text("Distância até o ônibus: $distToBus", style = MaterialTheme.typography.bodyLarge)
                Text("Tempo até o destino final: $etaFinal", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun busIconFromEmoji(context: Context, emoji: String, sizeDp: Int = 48): BitmapDescriptor {
    val scale = context.resources.displayMetrics.density
    val sizePx = (sizeDp * scale).toInt()

    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizePx * 0.85f
        textAlign = Paint.Align.CENTER
    }

    val x = sizePx / 2f
    val y = sizePx / 2f - (paint.descent() + paint.ascent()) / 2f
    canvas.drawText(emoji, x, y, paint)

    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

data class Stop(val name: String, val time: String, val latLng: LatLng)

@Composable
fun DriverLoginScreen(navController: NavController) {
    val context = LocalContext.current
    val auth = remember { AuthStore(context) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val retrofit = remember {
        Retrofit.Builder()
            .baseUrl("http://10.0.2.2:8000/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    val api = remember { retrofit.create(BusApi::class.java) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Acesso Motorista", style = MaterialTheme.typography.titleLarge)

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Usuário") },
                    singleLine = true
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Senha") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )

                if (error != null) {
                    Text(error!!, color = Color(0xFFC62828))
                }

                Button(
                    onClick = {
                        if (loading) return@Button
                        error = null
                        loading = true
                        scope.launch {
                            try {
                                val res = api.login(LoginBody(username.trim(), password))
                                auth.saveToken(res.token)
                                auth.saveUserEmail(username.trim())
                                auth.saveRole("driver")
                                navController.navigate("driver_screen") {
                                    popUpTo("login") { inclusive = false }
                                }
                            } catch (_: Exception) {
                                error = "Credenciais inválidas"
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) {
                    Text(if (loading) "Entrando..." else "Entrar")
                }

                OutlinedButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Voltar")
                }

                Text("Login demo: motorista / 1234", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// Gerador de rota simulada
fun generateSampleRoute(): List<Stop> {
    return listOf(
        Stop("Parada 1", "08:00", LatLng(-15.88, -52.30)),
        Stop("Parada 2", "08:10", LatLng(-15.89, -52.31)),
        Stop("Parada 3", "08:20", LatLng(-15.90, -52.32))
    )
}



