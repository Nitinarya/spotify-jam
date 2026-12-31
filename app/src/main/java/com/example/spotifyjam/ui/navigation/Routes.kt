package com.example.spotifyjam.ui.navigation

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val LIBRARY = "library"
    const val ROOM = "room/{roomId}"
    const val SEARCH = "search/{roomId}?isHost={isHost}"

    fun room(roomId: String) = "room/$roomId"
    fun search(roomId: String, isHost: Boolean) = "search/$roomId?isHost=$isHost"
}
