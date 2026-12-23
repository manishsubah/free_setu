package com.manish.subah.free_file_sharing

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
