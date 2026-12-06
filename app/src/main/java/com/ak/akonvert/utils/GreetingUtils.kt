package com.ak.akonvert.utils

import java.time.LocalTime

object GreetingUtils {
    fun greetingForTime(time: LocalTime = LocalTime.now()): String {
        return when (time.hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Ready to convert"
        }
    }
}
