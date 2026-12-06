package com.ak.akonvert.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Top-level navigation tabs required across AKONVERT.
 */
enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(
        route = "home",
        label = "Home",
        icon = Icons.Rounded.Home
    ),
    TOOLS(
        route = "tools?categoryId={categoryId}",
        label = "Tools",
        icon = Icons.Rounded.Build
    ),
    HISTORY(
        route = "history",
        label = "History",
        icon = Icons.Rounded.History
    ),
    MY_FILES(
        route = "my_files",
        label = "My Files",
        icon = Icons.Rounded.Folder
    ),
    SETTINGS(
        route = "settings",
        label = "Settings",
        icon = Icons.Rounded.Settings
    );

    companion object {
        fun toolsRoute(categoryId: String? = null): String {
            return if (categoryId == null) "tools" else "tools?categoryId=$categoryId"
        }
    }
}

object AkonvertRoutes {
    const val SPLASH = "splash"
    const val TOOL_DETAIL = "tool_detail/{toolId}"

    fun toolDetail(toolId: String): String = "tool_detail/$toolId"
}
