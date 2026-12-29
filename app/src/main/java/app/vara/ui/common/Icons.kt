package app.vara.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector

/** Icons offered for channel and topic pictures. Keys are stored in the database: never rename one. */
object PicIcons {
    val all: List<Pair<String, ImageVector>> = listOf(
        "favorite" to Icons.Rounded.Favorite,
        "fitness_center" to Icons.Rounded.FitnessCenter,
        "self_improvement" to Icons.Rounded.SelfImprovement,
        "directions_run" to Icons.AutoMirrored.Rounded.DirectionsRun,
        "restaurant" to Icons.Rounded.Restaurant,
        "bedtime" to Icons.Rounded.Bedtime,
        "medical_services" to Icons.Rounded.MedicalServices,
        "science" to Icons.Rounded.Science,
        "coffee" to Icons.Rounded.Coffee,
        "code" to Icons.Rounded.Code,
        "cloud" to Icons.Rounded.Cloud,
        "web" to Icons.Rounded.Language,
        "work" to Icons.Rounded.Work,
        "school" to Icons.Rounded.School,
        "quiz" to Icons.Rounded.Quiz,
        "payments" to Icons.Rounded.Payments,
        "flag" to Icons.Rounded.Flag,
        "lightbulb" to Icons.Rounded.Lightbulb,
        "menu_book" to Icons.AutoMirrored.Rounded.MenuBook,
        "format_quote" to Icons.Rounded.FormatQuote,
        "account_tree" to Icons.Rounded.AccountTree,
        "data_object" to Icons.Rounded.DataObject,
        "forum" to Icons.Rounded.Forum,
        "send" to Icons.AutoMirrored.Rounded.Send,
        "air" to Icons.Rounded.Air,
        "checkroom" to Icons.Rounded.Checkroom,
        "edit_note" to Icons.Rounded.EditNote,
        "description" to Icons.Rounded.Description,
        "home" to Icons.Rounded.Home,
        "flight" to Icons.Rounded.Flight,
        "savings" to Icons.Rounded.Savings,
        "shopping" to Icons.Rounded.ShoppingCart,
        "pets" to Icons.Rounded.Pets,
        "tag" to Icons.Rounded.Tag,
    )
    private val map = all.toMap()
    fun of(key: String?): ImageVector? = key?.let { map[it] }

    val hues = listOf(350, 15, 45, 100, 160, 200, 240, 280, 320)
}
