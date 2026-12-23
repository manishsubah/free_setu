package com.manishsubah.freesetu

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
