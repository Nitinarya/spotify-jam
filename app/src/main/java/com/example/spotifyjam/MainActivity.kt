package com.example.spotifyjam

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.spotifyjam.ui.home.HomeScreen
import com.example.spotifyjam.ui.library.LibraryScreen
import com.example.spotifyjam.ui.login.LoginScreen
import com.example.spotifyjam.ui.navigation.Routes
import com.example.spotifyjam.ui.room.RoomScreen
import com.example.spotifyjam.ui.search.SearchScreen
import com.example.spotifyjam.ui.theme.SpotifyJamTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SpotifyJamTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    JamNavHost()
                }
            }
        }
    }
}

@Composable
private fun JamNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(
                onContinue = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenRoom = { roomId ->
                    navController.navigate(Routes.room(roomId))
                },
                onOpenLibrary = {
                    navController.navigate(Routes.LIBRARY)
                },
            )
        }
        composable(Routes.LIBRARY) {
            LibraryScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.ROOM,
            arguments = listOf(navArgument("roomId") { type = NavType.StringType }),
        ) {
            RoomScreen(
                onLeave = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onSearch = { roomId, isHost ->
                    navController.navigate(Routes.search(roomId, isHost))
                },
            )
        }
        composable(
            route = Routes.SEARCH,
            arguments = listOf(
                navArgument("roomId") { type = NavType.StringType },
                navArgument("isHost") {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) {
            SearchScreen(onBack = { navController.popBackStack() })
        }
    }
}
