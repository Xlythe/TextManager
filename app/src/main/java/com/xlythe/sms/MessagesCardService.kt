package com.xlythe.sms

import android.content.Intent
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.core.app.TaskStackBuilder
import com.xlythe.saolauncher.menu.cards.Conversation
import com.xlythe.saolauncher.menu.cards.MESSAGES_CARD_LIMIT
import com.xlythe.saolauncher.menu.cards.MessagesCard
import com.xlythe.saolauncher.menu.embed.LocalCardLauncher
import com.xlythe.saolauncher.menu.embed.LocalCardStackLauncher
import com.xlythe.saolauncher.menu.embed.MenuCardService
import com.xlythe.sms.receiver.MessageReceiver
import com.xlythe.sms.util.DateFormatter
import com.xlythe.sms.util.PermissionUtils
import com.xlythe.textmanager.MessageObserver
import com.xlythe.textmanager.text.Contact
import com.xlythe.textmanager.text.TextManager
import com.xlythe.textmanager.text.Thread
import com.xlythe.textmanager.text.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Draws Fetch's card in SAO Launcher's menu: the inbox's latest conversations, from the same
 * provider and organization as the thread list, kept current while the card shows. A conversation
 * opens in the app, + starts a new message and ◎ opens the inbox. Until Fetch is the default SMS
 * app with its permissions, the card says what's missing and both keys open the inbox, which asks.
 */
@RequiresApi(Build.VERSION_CODES.R)
class MessagesCardService : MenuCardService() {
    override val trustedHosts: Set<String> = setOf(SAO_LAUNCHER_CERTIFICATE)

    @Composable
    override fun Card(key: String) {
        val launch = LocalCardLauncher.current
        val launchStack = LocalCardStackLauncher.current
        val manager = remember { TextManager.getInstance(this) }
        val inbox = Intent(this, MainActivity::class.java)
        val title = getString(R.string.app_name)
        val missing = remember { setupMessage(manager) }
        if (missing != null) {
            MessagesCard(
                title,
                emptyList(),
                getString(missing),
                onConversation = {},
                onCompose = { launch(inbox) },
                onOpen = { launch(inbox) },
            )
            return
        }

        // Counts the provider's changes, so the threads reload after each one.
        var changes by remember { mutableIntStateOf(0) }
        DisposableEffect(manager) {
            val observer = MessageObserver { changes++ }
            manager.registerObserver(observer)
            onDispose { manager.unregisterObserver(observer) }
        }
        // Keeps the last threads while newer ones load, and is null only until the first load.
        val threads by produceState<List<CardThread>?>(null, changes) {
            value = withContext(Dispatchers.IO) { latestThreads(manager) }
        }
        val shown = threads.orEmpty()
        MessagesCard(
            title,
            shown.map { it.conversation },
            getString(R.string.inbox_empty),
            onConversation = { index -> launchStack(conversationStack(shown[index].id)) },
            onCompose = { launch(Intent(this, ComposeActivity::class.java)) },
            onOpen = { launch(inbox) },
            // Nothing is said while the first load runs, rather than claiming the inbox is empty.
            loading = threads == null,
        )
    }

    /** The conversation over the inbox, as a notification opens it, so Back reaches the inbox. */
    private fun conversationStack(thread: String): List<Intent> =
        TaskStackBuilder.create(this)
            .addParentStack(MessageActivity::class.java)
            .addNextIntent(Intent(this, MessageActivity::class.java).putExtra(MessageActivity.EXTRA_THREAD_ID, thread))
            .intents
            .toList()

    /** What the inbox would ask for before it shows threads, or null when it has everything. */
    private fun setupMessage(manager: TextManager): Int? = when {
        !manager.isDefaultSmsPackage -> R.string.default_sms_title
        !PermissionUtils.hasPermissions(this, *MainActivity.REQUIRED_PERMISSIONS) -> R.string.error_permissions_not_granted
        else -> null
    }

    /**
     * The newest conversations the inbox lists, in its order: the provider's, or with pinned,
     * archived and spam conversations sorted as the inbox sorts them once the user has organized it.
     */
    @WorkerThread
    private fun latestThreads(manager: TextManager): List<CardThread> = try {
        val organization = InboxOrganization(this, manager)
        val threads = if (organization.hasSavedState()) {
            organization.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX).threads
                .filter { it.latestMessage != null }
                .take(MESSAGES_CARD_LIMIT)
        } else {
            manager.threadCursor.use { cursor ->
                // The cursor comes back past its last row, having been read to find each latest message.
                cursor.moveToPosition(-1)
                generateSequence { if (cursor.moveToNext()) cursor.thread else null }
                    .filter { it.latestMessage != null }
                    .take(MESSAGES_CARD_LIMIT)
                    .toList()
            }
        }
        threads.map { cardThread(manager, it) }
    } catch (revoked: SecurityException) {
        // A permission was taken away while the card showed.
        emptyList()
    }

    /** Describes [thread] as the thread list does: its members, newest message, time and unread state. */
    @WorkerThread
    private fun cardThread(manager: TextManager, thread: Thread): CardThread {
        val latest = thread.latestMessage
        val members = manager.getMembersExceptMe(latest).get()
        val body = latest.body
        val snippet = if (!body.isNullOrBlank()) {
            // The card shows one line, so a message's lines run together rather than stop at the first.
            body.replace(LINE_BREAKS, " ")
        } else {
            latest.attachment?.let { MessageReceiver.attachmentLabel(this, it) }.orEmpty()
        }
        val conversation = Conversation(
            Utils.join(", ", members, Contact::getDisplayName),
            snippet,
            DateFormatter.getFormattedDate(this, latest),
            manager.getUnreadCount(thread) > 0,
            members.singleOrNull()?.let(::photo),
        )
        return CardThread(thread.id, conversation)
    }

    /** The contact's photo at the size the card's badge shows it, or null if they have none. */
    @WorkerThread
    private fun photo(contact: Contact): Painter? {
        val uri = contact.thumbnailUri ?: contact.photoUri ?: return null
        val size = BADGE_DP * resources.displayMetrics.density
        return try {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                // Scales the shorter side to the badge, which crops the rest.
                val scale = minOf(1f, size / minOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                // Software, so any canvas the card's window gets can draw it.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            BitmapPainter(bitmap.asImageBitmap())
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read a contact's photo", e)
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "Couldn't read a contact's photo", e)
            null
        }
    }

    /** A conversation as the card lists it, with the thread it opens. */
    private class CardThread(
        /** The thread's id, which MessageActivity opens. */
        val id: String,
        /** What the card shows for it. */
        val conversation: Conversation,
    )

    private companion object {
        const val TAG = "MessagesCardService"

        /** The size, in dp, of the badge the card shows a contact's photo in. */
        const val BADGE_DP = 34

        /** Line breaks in a message, which the card's one-line snippet replaces with spaces. */
        val LINE_BREAKS = Regex("\\s*\\R\\s*")
    }
}
