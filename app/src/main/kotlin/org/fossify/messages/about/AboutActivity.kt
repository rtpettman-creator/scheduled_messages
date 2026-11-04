package org.fossify.messages.about

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.fossify.commons.activities.LicenseActivity
import org.fossify.commons.helpers.APP_LICENSES
import org.fossify.commons.helpers.LICENSE_EVENT_BUS
import org.fossify.commons.helpers.LICENSE_INDICATOR_FAST_SCROLL
import org.fossify.commons.helpers.LICENSE_SMS_MMS
import org.fossify.messages.BuildConfig
import org.fossify.messages.R
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.theme.AppTheme

private const val UPSTREAM_URL = "https://github.com/FossifyOrg/Messages"
private const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

private val FEATURES = listOf(
    "Scheduled texts" to "Weekly schedules that fetch a message from Google Apps Script and text a group, per person or as one group text.",
    "Folders & rules" to "Email-style folders with rules (short codes, verification codes, phrases, regex) in one priority order.",
    "Copy codes" to "Verification-code texts get a Copy button on the notification.",
    "Templates" to "Reusable messages with contact names, saved values and fill-in blanks.",
    "Reminders" to "Remind yourself to reply to a conversation, or set a to-do.",
    "Tags" to "Tag conversations and messages, search with #tag, and delete by tag.",
    "History & backup" to "Searchable history of scheduled sends, reply logging, and setup export/import.",
)

/** About this app. Replaces the Fossify Commons About page while keeping the upstream credit. */
class AboutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { AboutScreen(onBack = ::finish) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    val faq = listOf(
        "Why aren't others getting my group texts?" to
            "Group texts are sent as MMS, which needs mobile data even when you're on Wi-Fi. If one person never gets them, check their number is saved with the full area code.",
        stringResource(R.string.faq_2_title) to stringResource(R.string.faq_2_text),
        "Why didn't a scheduled text go out on time?" to
            "Open Scheduled texts and fix anything on the cards at the top: SMS permission, alarms & reminders, and battery set to Unrestricted. The Activity tab shows what happened on each run.",
        "Does it need to be the default SMS app?" to
            "Yes. Texts are saved to your conversations by the default SMS app, so scheduled and group sends only work while this app is the default.",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(64.dp))
                    }
                }
                Column {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                "A text messaging app with scheduling, folders and a few extras built in.",
                style = MaterialTheme.typography.bodyLarge,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("What's included")
                AppCard {
                    FEATURES.forEachIndexed { i, (title, text) ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Questions")
                faq.forEach { (q, a) -> FaqItem(q, a) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Credits & licenses")
                AppCard {
                    Text(
                        "Based on Fossify Messages, made by the Fossify contributors and released under the " +
                            "GNU General Public License v3. This app is also GPL-3.0, so its source must stay available " +
                            "to anyone you give it to.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                LinkRow("Fossify Messages source code") { open(UPSTREAM_URL) }
                LinkRow("GNU GPL v3 license") { open(GPL_URL) }
                LinkRow("Third-party licenses") {
                    context.startActivity(
                        Intent(context, LicenseActivity::class.java)
                            .putExtra(APP_LICENSES, LICENSE_EVENT_BUS or LICENSE_SMS_MMS or LICENSE_INDICATOR_FAST_SCROLL)
                    )
                }
            }
        }
    }
}

@Composable
private fun FaqItem(question: String, answer: String) {
    var open by remember { mutableStateOf(false) }
    AppCard(onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(question, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (open) Text(answer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
