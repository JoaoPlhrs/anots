package app.anots.android.ui.spaces

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val SpaceIconSet: List<Pair<String, ImageVector>> = listOf(
    "notes" to Icons.AutoMirrored.Outlined.Notes,
    "person" to Icons.Outlined.Person,
    "key" to Icons.Outlined.Key,
    "school" to Icons.Outlined.School,
    "lightbulb" to Icons.Outlined.Lightbulb,
    "work" to Icons.Outlined.Work,
    "book" to Icons.Outlined.AutoStories,
    "star" to Icons.Outlined.Star,
    "heart" to Icons.Outlined.Favorite,
    "travel" to Icons.Outlined.Flight,
    "code" to Icons.Outlined.Code,
    "music" to Icons.Outlined.MusicNote,
    "fitness" to Icons.Outlined.FitnessCenter,
    "home" to Icons.Outlined.Home,
    "pets" to Icons.Outlined.Pets,
    "shopping" to Icons.Outlined.ShoppingCart,
    "shield" to Icons.Outlined.Shield,
    "bolt" to Icons.Outlined.Bolt,
    "palette" to Icons.Outlined.Palette,
)

private val byName = SpaceIconSet.toMap()

/** Space icon: one of the built-in symbols or an emoji ("emoji:🦸"). */
@Composable
fun SpaceIcon(icon: String, color: Color, size: Int = 40, locked: Boolean = false) {
    Box(Modifier.size(size.dp).background(color.copy(alpha = 0.18f), RoundedCornerShape((size * 0.3).dp)), contentAlignment = Alignment.Center) {
        when {
            locked -> Icon(Icons.Outlined.Lock, contentDescription = "Protegido", tint = color, modifier = Modifier.size((size * 0.5).dp))
            icon.startsWith("emoji:") -> Text(icon.removePrefix("emoji:"), fontSize = (size * 0.48).sp)
            else -> Icon(byName[icon] ?: Icons.AutoMirrored.Outlined.Notes, contentDescription = null, tint = color, modifier = Modifier.size((size * 0.55).dp))
        }
    }
}
