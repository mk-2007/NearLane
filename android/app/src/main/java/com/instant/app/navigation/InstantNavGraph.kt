package com.instant.app.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.instant.app.ui.screens.HomeScreen
import com.instant.feature.pairing.PairingScreen
import com.instant.feature.receive.ReceiveScreen
import com.instant.feature.send.SendScreen

object Routes {
    const val HOME = "home"
    const val SEND = "send"
    const val PAIRING = "pairing"
    const val RECEIVE = "receive"
}

@Composable
fun InstantNavGraph(navController: NavHostController = rememberNavController()) {
    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onSend = { navController.navigate(Routes.SEND) },
                onReceive = { navController.navigate(Routes.RECEIVE) }
            )
        }
        composable(Routes.SEND) {
            SendScreen(onPickFiles = { /* launch SAF ACTION_OPEN_DOCUMENT via Activity result contract */ })
        }
        composable(Routes.PAIRING) { PairingScreen() }
        composable(Routes.RECEIVE) { ReceiveScreen() }
    }
}
