package org.fossify.messages.activities

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.provider.Telephony
import android.text.TextUtils
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.chip.Chip
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.checkAppSideloading
import org.fossify.commons.extensions.checkWhatsNew
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.LOWER_ALPHA
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.PERMISSION_READ_SMS
import org.fossify.commons.helpers.PERMISSION_SEND_SMS
import org.fossify.commons.helpers.SHORT_ANIMATION_DURATION
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import org.fossify.commons.models.Release
import org.fossify.messages.BuildConfig
import org.fossify.messages.R
import org.fossify.messages.adapters.ConversationsAdapter
import org.fossify.messages.adapters.SearchResultsAdapter
import org.fossify.messages.databinding.ActivityMainBinding
import org.fossify.messages.extensions.checkAndDeleteOldRecycleBinMessages
import org.fossify.messages.extensions.clearAllMessagesIfNeeded
import org.fossify.messages.extensions.clearExpiredScheduledMessages
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.SEARCHED_MESSAGE_ID
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.Events
import org.fossify.messages.models.Message
import org.fossify.messages.models.SearchResult
import org.fossify.messages.about.AboutActivity
import org.fossify.messages.autoreply.AutoRepliesActivity
import org.fossify.messages.backup.BackupActivity
import org.fossify.messages.folders.FoldersActivity
import org.fossify.messages.quickfilters.QuickFilter
import org.fossify.messages.quickfilters.QuickFilters
import org.fossify.messages.quickfilters.QuickFiltersActivity
import org.fossify.messages.scheduled.work.ReplyTracker
import org.fossify.messages.reminders.RemindersActivity
import org.fossify.messages.summary.SummaryActivity
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Folder
import org.fossify.messages.scheduled.ui.ScheduledTextsActivity
import org.fossify.messages.tags.TagsActivity
import org.fossify.messages.templates.TemplatesActivity
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true
    
    private val MAKE_DEFAULT_APP_REQUEST = 1

    // Folders: null = Inbox (conversations not filed in any folder)
    private var selectedFolderId: Long? = null

    /** Set by long-pressing a folder tab: select everything once the list shows that folder. */
    private var selectAllAfterUpdate = false
    private var folders: List<Folder> = emptyList()
    private var folderOfThread: Map<Long, Long> = emptyMap()
    private var allConversations: ArrayList<Conversation>? = null
    private var showUnreadOnly = false

    // Quick filters: chips of chosen people and keywords under the tabs; null = no filter
    private var quickFilters: List<QuickFilter> = emptyList()
    private var selectedQuickFilterId: Long? = null
    /** Threads the selected filter matched: group members and keyword searches (looked up off the main thread). */
    private var quickFilterThreads: Set<Long> = emptySet()

    private var storedTextColor = 0
    private var storedFontSize = 0
    private var lastSearchedText = ""
    private var bus: EventBus? = null

    private val binding by viewBinding(ActivityMainBinding::inflate)

    @SuppressLint("InlinedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)
        setupOptionsMenu()
        refreshMenuItems()

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.conversationsList))

        checkAndDeleteOldRecycleBinMessages()
        clearAllMessagesIfNeeded {
            loadMessages()
        }

        if (checkAppSideloading()) {
            return
        }
    }

    override fun onResume() {
        super.onResume()
        updateMenuColors()
        refreshMenuItems()

        getOrCreateConversationsAdapter().apply {
            if (storedTextColor != getProperTextColor()) {
                updateTextColor(getProperTextColor())
            }

            if (storedFontSize != config.fontSize) {
                updateFontSize()
            }

            updateDrafts()
        }

        updateTextColors(binding.mainCoordinator)
        binding.searchHolder.setBackgroundColor(getProperBackgroundColor())

        val properPrimaryColor = getProperPrimaryColor()
        binding.noConversationsPlaceholder2.setTextColor(properPrimaryColor)
        binding.noConversationsPlaceholder2.underlineText()
        binding.conversationsFastscroller.updateColors(properPrimaryColor)
        binding.conversationsProgressBar.setIndicatorColor(properPrimaryColor)
        binding.conversationsProgressBar.trackColor = properPrimaryColor.adjustAlpha(LOWER_ALPHA)
        checkShortcut()
        refreshFolders()
    }

    override fun onPause() {
        super.onPause()
        storeStateVariables()
    }

    override fun onDestroy() {
        super.onDestroy()
        bus?.unregister(this)
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            appLockManager.lock()
            false
        }
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.requireToolbar().inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(true)
        binding.mainMenu.setupMenu()

        binding.mainMenu.onSearchClosedListener = {
            fadeOutSearch()
        }

        binding.mainMenu.onSearchTextChangedListener = { text ->
            if (text.isNotEmpty()) {
                if (binding.searchHolder.alpha < 1f) {
                    binding.searchHolder.fadeIn()
                }
            } else {
                fadeOutSearch()
            }
            searchTextChanged(text)
        }

        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.show_scheduled_texts -> launchScheduledTexts()
                R.id.show_tags -> startActivity(Intent(applicationContext, TagsActivity::class.java))
                R.id.show_summary -> startActivity(Intent(applicationContext, SummaryActivity::class.java))
                R.id.show_reminders -> startActivity(Intent(applicationContext, RemindersActivity::class.java))
                R.id.show_auto_replies -> startActivity(Intent(applicationContext, AutoRepliesActivity::class.java))
                R.id.show_folders -> startActivity(Intent(applicationContext, FoldersActivity::class.java))
                R.id.show_quick_filters -> startActivity(QuickFiltersActivity.intent(this, folderId = selectedFolderId))
                R.id.show_templates -> startActivity(Intent(applicationContext, TemplatesActivity::class.java))
                R.id.show_backup -> startActivity(Intent(applicationContext, BackupActivity::class.java))
                R.id.show_recycle_bin -> launchRecycleBin()
                R.id.show_archived -> launchArchivedConversations()
                R.id.settings -> launchSettings()
                R.id.about -> launchAbout()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun refreshMenuItems() {
        binding.mainMenu.requireToolbar().menu.apply {
            findItem(R.id.show_recycle_bin).isVisible = config.useRecycleBin
            findItem(R.id.show_archived).isVisible = config.isArchiveAvailable
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == MAKE_DEFAULT_APP_REQUEST) {
            if (resultCode == RESULT_OK) {
                askPermissions()
            } else {
                finish()
            }
        }
    }

    private fun storeStateVariables() {
        storedTextColor = getProperTextColor()
        storedFontSize = config.fontSize
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun loadMessages() {
        if (isQPlus()) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager!!.isRoleAvailable(RoleManager.ROLE_SMS)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_SMS)) {
                    askPermissions()
                } else {
                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
                    startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
                }
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
                finish()
            }
        } else {
            if (Telephony.Sms.getDefaultSmsPackage(this) == packageName) {
                askPermissions()
            } else {
                val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
                startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
            }
        }
    }

    // while SEND_SMS and READ_SMS permissions are mandatory, READ_CONTACTS is optional.
    // If we don't have it, we just won't be able to show the contact name in some cases
    private fun askPermissions() {
        handlePermission(PERMISSION_READ_SMS) {
            if (it) {
                handlePermission(PERMISSION_SEND_SMS) {
                    if (it) {
                        handlePermission(PERMISSION_READ_CONTACTS) {
                            handleNotificationPermission { granted ->
                                if (!granted) {
                                    PermissionRequiredDialog(
                                        activity = this,
                                        textId = org.fossify.commons.R.string.allow_notifications_incoming_messages,
                                        positiveActionCallback = { openNotificationSettings() })
                                }
                            }

                            initMessenger()
                            bus = EventBus.getDefault()
                            try {
                                bus!!.register(this)
                            } catch (_: Exception) {
                            }
                        }
                    } else {
                        finish()
                    }
                }
            } else {
                finish()
            }
        }
    }

    private fun initMessenger() {
        checkWhatsNewDialog()
        storeStateVariables()
        getCachedConversations()
        binding.noConversationsPlaceholder2.setOnClickListener {
            launchNewConversation()
        }

        binding.conversationsFab.setOnClickListener {
            launchNewConversation()
        }
    }

    private fun getCachedConversations() {
        ensureBackgroundThread {
            val conversations = try {
                conversationsDB.getNonArchived().toMutableList() as ArrayList<Conversation>
            } catch (_: Exception) {
                ArrayList()
            }

            val archived = try {
                conversationsDB.getAllArchived()
            } catch (_: Exception) {
                listOf()
            }
            loadFolderState()

            runOnUiThread {
                setupConversations(conversations, cached = true)
                getNewConversations(
                    (conversations + archived).toMutableList() as ArrayList<Conversation>
                )
            }
            conversations.forEach {
                clearExpiredScheduledMessages(it.threadId)
            }
        }
    }

    private fun getNewConversations(cachedConversations: ArrayList<Conversation>) {
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        ensureBackgroundThread {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val conversations = getConversations(privateContacts = privateContacts)

            conversations.forEach { clonedConversation ->
                val threadIds = cachedConversations.map { it.threadId }
                if (!threadIds.contains(clonedConversation.threadId)) {
                    conversationsDB.insertOrUpdate(clonedConversation)
                    cachedConversations.add(clonedConversation)
                }
            }

            cachedConversations.forEach { cachedConversation ->
                val threadId = cachedConversation.threadId

                val isTemporaryThread = cachedConversation.isScheduled
                val isConversationDeleted = !conversations.map { it.threadId }.contains(threadId)
                if (isConversationDeleted && !isTemporaryThread) {
                    conversationsDB.deleteThreadId(threadId)
                }

                val newConversation =
                    conversations.find { it.phoneNumber == cachedConversation.phoneNumber }
                if (isTemporaryThread && newConversation != null) {
                    // delete the original temporary thread and move any scheduled messages
                    // to the new thread
                    conversationsDB.deleteThreadId(threadId)
                    messagesDB.getScheduledThreadMessages(threadId)
                        .forEach { message ->
                            messagesDB.insertOrUpdate(
                                message.copy(threadId = newConversation.threadId)
                            )
                        }
                    insertOrUpdateConversation(newConversation, cachedConversation)
                }
            }

            cachedConversations.forEach { cachedConv ->
                val conv = conversations.find {
                    it.threadId == cachedConv.threadId && !Conversation.areContentsTheSame(
                        old = cachedConv, new = it
                    )
                }
                if (conv != null) {
                    // FIXME: Scheduled message date is being reset here. Conversations with
                    //  scheduled messages will have their original date.
                    insertOrUpdateConversation(conv)
                }
            }

            val nonArchived = conversationsDB.getNonArchived() as ArrayList<Conversation>
            loadFolderState()
            runOnUiThread {
                setupConversations(nonArchived)
            }

            if (config.appRunCount == 1) {
                conversations.map { it.threadId }.forEach { threadId ->
                    val messages = getMessages(threadId, includeScheduledMessages = false)
                    messages.chunked(30).forEach { currentMessages ->
                        messagesDB.insertMessages(*currentMessages.toTypedArray())
                    }
                }
            }
        }
    }

    private fun getOrCreateConversationsAdapter(): ConversationsAdapter {
        var currAdapter = binding.conversationsList.adapter
        if (currAdapter == null) {
            hideKeyboard()
            currAdapter = ConversationsAdapter(
                activity = this,
                recyclerView = binding.conversationsList,
                onRefresh = { notifyDatasetChanged() },
                itemClick = { handleConversationClick(it) }
            )

            binding.conversationsList.adapter = currAdapter
            if (areSystemAnimationsEnabled) {
                binding.conversationsList.scheduleLayoutAnimation()
            }
        }
        return currAdapter as ConversationsAdapter
    }

    private fun setupConversations(
        conversations: ArrayList<Conversation>,
        cached: Boolean = false,
    ) {
        allConversations = conversations
        renderFolderTabs(conversations)
        renderQuickFilters()
        val quickFilter = tabQuickFilters().firstOrNull { it.id == selectedQuickFilterId }
        val quickKeys = quickFilter?.let { QuickFilters.keys(it) }
        val sortedConversations = conversations
            .filter { folderOfThread[it.threadId] == selectedFolderId && (!showUnreadOnly || !it.read) }
            .filter {
                // the number check also catches a conversation that started after the last lookup
                quickKeys == null || it.threadId in quickFilterThreads ||
                    (!it.isGroupConversation && ReplyTracker.key(it.phoneNumber) in quickKeys)
            }
            .sortedWith(
                compareByDescending<Conversation> {
                    config.pinnedConversations.contains(it.threadId.toString())
                }.thenByDescending { it.date }
            ).toMutableList() as ArrayList<Conversation>

        if (cached && config.appRunCount == 1) {
            // there are no cached conversations on the first run so we show the
            // loading placeholder and progress until we are done loading from telephony
            showOrHideProgress(conversations.isEmpty())
        } else {
            showOrHideProgress(false)
            showOrHidePlaceholder(sortedConversations.isEmpty())
        }

        try {
            getOrCreateConversationsAdapter().apply {
                updateConversations(sortedConversations) {
                    if (!cached) {
                        showOrHidePlaceholder(currentList.isEmpty())
                    }
                    if (selectAllAfterUpdate) {
                        selectAllAfterUpdate = false
                        selectAllConversations()
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showOrHideProgress(show: Boolean) {
        if (show) {
            binding.conversationsProgressBar.show()
            binding.noConversationsPlaceholder.beVisible()
            binding.noConversationsPlaceholder.text = getString(R.string.loading_messages)
        } else {
            binding.conversationsProgressBar.hide()
            binding.noConversationsPlaceholder.beGone()
        }
    }

    private fun showOrHidePlaceholder(show: Boolean) {
        binding.conversationsFastscroller.beGoneIf(show)
        binding.noConversationsPlaceholder.beVisibleIf(show)
        binding.noConversationsPlaceholder.text =
            getString(if (showUnreadOnly) R.string.no_unread_conversations else R.string.no_conversations_found)
        binding.noConversationsPlaceholder2.beVisibleIf(show && !showUnreadOnly)
    }

    /** Reads folders and which conversation is in which. Blocking; call off the main thread. */
    private fun loadFolderState() {
        try {
            val dao = AppDatabase.get(this).dao()
            folders = dao.foldersSync()
            folderOfThread = dao.threadFoldersSync().associate { it.threadId to it.folderId }
            if (folders.none { it.id == selectedFolderId }) selectedFolderId = null
            loadQuickFilterState()
        } catch (_: Exception) {
            folders = emptyList()
            folderOfThread = emptyMap()
            selectedFolderId = null
        }
    }

    /**
     * The Unread filter chip, then Inbox + one chip per folder with its unread count.
     * The folder chips are hidden when there are no folders.
     */
    private fun renderFolderTabs(conversations: List<Conversation>) {
        val primary = getProperPrimaryColor()
        val textColor = getProperTextColor()
        val checkedState = intArrayOf(android.R.attr.state_checked)
        val background = ColorStateList(arrayOf(checkedState, intArrayOf()), intArrayOf(primary, Color.TRANSPARENT))
        val text = ColorStateList(arrayOf(checkedState, intArrayOf()), intArrayOf(primary.getContrastColor(), textColor))
        fun Chip.style() {
            chipBackgroundColor = background
            setTextColor(text)
            chipStrokeColor = ColorStateList.valueOf(textColor.adjustAlpha(LOWER_ALPHA))
            chipStrokeWidth = resources.displayMetrics.density
        }

        fun unread(folderId: Long?) =
            conversations.count { !it.read && folderOfThread[it.threadId] == folderId }

        binding.unreadFilter.apply {
            style()
            setOnCheckedChangeListener(null)
            isChecked = showUnreadOnly
            val count = unread(selectedFolderId)
            this.text = if (count > 0) "${getString(R.string.unread_filter)} · $count" else getString(R.string.unread_filter)
            setOnCheckedChangeListener { _, checked ->
                showUnreadOnly = checked
                allConversations?.let { setupConversations(it) }
                binding.conversationsList.scrollToPosition(0)
            }
        }

        val group = binding.folderTabs
        group.setOnCheckedStateChangeListener(null)
        group.removeAllViews()
        group.beVisibleIf(folders.isNotEmpty())
        if (folders.isEmpty()) return

        val tabs = listOf<Pair<Long?, String>>(null to getString(R.string.inbox)) + folders.map { it.id to it.name }
        tabs.forEach { (id, name) ->
            val count = unread(id)
            group.addView(Chip(this).apply {
                this.id = View.generateViewId()
                tag = id
                this.text = if (count > 0) "$name · $count" else name
                isCheckable = true
                isCheckedIconVisible = false
                isChecked = id == selectedFolderId
                style()
                // Long-press: open this folder with all its conversations selected, ready to delete.
                setOnLongClickListener {
                    if (selectedFolderId != id) {
                        selectedFolderId = id
                        selectedQuickFilterId = null
                        // The list updates asynchronously; setupConversations selects once it's in.
                        selectAllAfterUpdate = true
                        allConversations?.let { setupConversations(it) }
                    } else {
                        (binding.conversationsList.adapter as? ConversationsAdapter)?.selectAllConversations()
                    }
                    true
                }
            })
        }
        group.setOnCheckedStateChangeListener { g, checkedIds ->
            val chip = checkedIds.firstOrNull()?.let { g.findViewById<Chip>(it) } ?: return@setOnCheckedStateChangeListener
            selectedFolderId = chip.tag as Long?
            // quick filters belong to one tab: switching tabs clears the one picked
            selectedQuickFilterId = null
            allConversations?.let { setupConversations(it) }
            binding.conversationsList.scrollToPosition(0)
        }
    }

    /** Reads the quick filters and finds the group texts the selected one includes. Blocking. */
    private fun loadQuickFilterState() {
        quickFilters = QuickFilters.load(this)
        val selected = quickFilters.firstOrNull { it.id == selectedQuickFilterId }
        if (selected == null) {
            selectedQuickFilterId = null
            quickFilterThreads = emptySet()
            return
        }
        quickFilterThreads = QuickFilters.matchingThreads(this, selected, allConversations.orEmpty())
    }

    /** The quick filters set to show under the selected tab. A filter whose folder was deleted shows under Inbox. */
    private fun tabQuickFilters(): List<QuickFilter> = quickFilters.filter { filter ->
        val tab = filter.folderId?.takeIf { id -> folders.any { it.id == id } }
        tab == selectedFolderId
    }

    /** One chip per quick filter of this tab; tap again to clear it, long-press to edit it. Hidden when there are none. */
    private fun renderQuickFilters() {
        val primary = getProperPrimaryColor()
        val textColor = getProperTextColor()
        val checkedState = intArrayOf(android.R.attr.state_checked)
        val background = ColorStateList(arrayOf(checkedState, intArrayOf()), intArrayOf(primary, Color.TRANSPARENT))
        val text = ColorStateList(arrayOf(checkedState, intArrayOf()), intArrayOf(primary.getContrastColor(), textColor))

        val group = binding.quickFilters
        group.setOnCheckedStateChangeListener(null)
        group.removeAllViews()
        val shown = tabQuickFilters()
        binding.quickFiltersHolder.beVisibleIf(shown.isNotEmpty())
        shown.forEach { filter ->
            group.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = filter.id
                this.text = filter.name
                isCheckable = true
                isCheckedIconVisible = false
                isChecked = filter.id == selectedQuickFilterId
                chipBackgroundColor = background
                setTextColor(text)
                chipStrokeColor = ColorStateList.valueOf(textColor.adjustAlpha(LOWER_ALPHA))
                chipStrokeWidth = resources.displayMetrics.density
                setOnLongClickListener {
                    startActivity(QuickFiltersActivity.intent(this@MainActivity, filter.id, selectedFolderId))
                    true
                }
            })
        }
        group.setOnCheckedStateChangeListener { g, checkedIds ->
            val chip = checkedIds.firstOrNull()?.let { g.findViewById<Chip>(it) }
            selectedQuickFilterId = chip?.tag as Long?
            ensureBackgroundThread {
                loadQuickFilterState()
                runOnUiThread {
                    allConversations?.let { setupConversations(it) }
                    binding.conversationsList.scrollToPosition(0)
                }
            }
        }
    }

    /** Picks up folder changes made in the Folders screen or the long-press menu. */
    private fun refreshFolders() {
        val conversations = allConversations ?: return
        ensureBackgroundThread {
            loadFolderState()
            runOnUiThread { setupConversations(conversations) }
        }
    }

    private fun fadeOutSearch() {
        binding.searchHolder.animate()
            .alpha(0f)
            .setDuration(SHORT_ANIMATION_DURATION)
            .withEndAction {
                binding.searchHolder.beGone()
                searchTextChanged("", true)
            }.start()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun notifyDatasetChanged() {
        getOrCreateConversationsAdapter().notifyDataSetChanged()
    }

    private fun handleConversationClick(any: Any) {
        Intent(this, ThreadActivity::class.java).apply {
            val conversation = any as Conversation
            putExtra(THREAD_ID, conversation.threadId)
            putExtra(THREAD_TITLE, conversation.title)
            startActivity(this)
        }
    }

    private fun launchNewConversation() {
        hideKeyboard()
        Intent(this, NewConversationActivity::class.java).apply {
            startActivity(this)
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcut() {
        val appIconColor = config.appIconColor
        if (config.lastHandledShortcutColor != appIconColor) {
            val newConversation = getCreateNewContactShortcut(appIconColor)

            val manager = getSystemService(ShortcutManager::class.java)
            try {
                manager.dynamicShortcuts = listOf(newConversation)
                config.lastHandledShortcutColor = appIconColor
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getCreateNewContactShortcut(appIconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.new_conversation)
        val drawable =
            AppCompatResources.getDrawable(this, org.fossify.commons.R.drawable.shortcut_plus)

        (drawable as LayerDrawable).findDrawableByLayerId(
            org.fossify.commons.R.id.shortcut_plus_background
        ).applyColorFilter(appIconColor)

        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, NewConversationActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        return ShortcutInfo.Builder(this, "new_conversation")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .setRank(0)
            .build()
    }

    private fun searchTextChanged(text: String, forceUpdate: Boolean = false) {
        if (!binding.mainMenu.isSearchOpen && !forceUpdate) {
            return
        }

        lastSearchedText = text
        binding.searchPlaceholder2.beGoneIf(text.length >= 2)
        if (text.length >= 2 && text.startsWith("#")) {
            ensureBackgroundThread {
                val results = tagSearchResults(text.drop(1).trim())
                if (text == lastSearchedText) renderSearchResults(results, "")
            }
        } else if (text.length >= 2) {
            ensureBackgroundThread {
                val searchQuery = "%$text%"
                val messages = messagesDB.getMessagesWithText(searchQuery)
                val conversations = conversationsDB.getConversationsWithText(searchQuery)
                if (text == lastSearchedText) {
                    showSearchResults(messages, conversations, text)
                }
            }
        } else {
            binding.searchPlaceholder.beVisible()
            binding.searchResultsList.beGone()
        }
    }

    private fun showSearchResults(
        messages: List<Message>,
        conversations: List<Conversation>,
        searchedText: String,
    ) {
        val searchResults = ArrayList<SearchResult>()
        conversations.forEach { conversation ->
            val date = (conversation.date * 1000L).formatDateOrTime(
                context = this,
                hideTimeOnOtherDays = true,
                showCurrentYear = true
            )

            val searchResult = SearchResult(
                messageId = -1,
                title = conversation.title,
                snippet = conversation.phoneNumber,
                date = date,
                threadId = conversation.threadId,
                photoUri = conversation.photoUri
            )
            searchResults.add(searchResult)
        }

        messages.sortedByDescending { it.id }.forEach { message ->
            var recipient = message.senderName
            if (recipient.isEmpty() && message.participants.isNotEmpty()) {
                val participantNames = message.participants.map { it.name }
                recipient = TextUtils.join(", ", participantNames)
            }

            val date = (message.date * 1000L).formatDateOrTime(
                context = this,
                hideTimeOnOtherDays = true,
                showCurrentYear = true
            )

            val searchResult = SearchResult(
                messageId = message.id,
                title = recipient,
                snippet = message.body,
                date = date,
                threadId = message.threadId,
                photoUri = message.senderPhotoUri,
                isMms = message.isMMS,
            )
            searchResults.add(searchResult)
        }

        renderSearchResults(searchResults, searchedText)
    }

    /** "#name" in the search box: conversations and messages carrying a tag whose name contains it. */
    private fun tagSearchResults(query: String): ArrayList<SearchResult> {
        val dao = AppDatabase.get(this).dao()
        val tagIds = dao.tagsSync().filter { it.name.contains(query, ignoreCase = true) }.map { it.id }.toSet()
        val results = ArrayList<SearchResult>()
        if (tagIds.isEmpty()) return results
        fun date(seconds: Int) = (seconds * 1000L).formatDateOrTime(this, hideTimeOnOtherDays = true, showCurrentYear = true)

        val threadIds = tagIds.flatMap { dao.threadsWithTag(it) }.distinct()
        threadIds.mapNotNull { conversationsDB.getConversationWithThreadId(it) }
            .sortedByDescending { it.date }
            .forEach { c -> results.add(SearchResult(-1, c.title, c.phoneNumber, date(c.date), c.threadId, c.photoUri)) }

        tagIds.flatMap { dao.messagesWithTag(it) }.distinctBy { it.messageId to it.isMms }
            .sortedByDescending { it.date }
            .forEach { m ->
                val c = conversationsDB.getConversationWithThreadId(m.threadId)
                results.add(
                    SearchResult(m.messageId, c?.title.orEmpty(), m.body, date(m.date), m.threadId, c?.photoUri.orEmpty(), m.isMms)
                )
            }
        return results
    }

    private fun renderSearchResults(searchResults: ArrayList<SearchResult>, searchedText: String) {
        runOnUiThread {
            binding.searchResultsList.beVisibleIf(searchResults.isNotEmpty())
            binding.searchPlaceholder.beVisibleIf(searchResults.isEmpty())

            val currAdapter = binding.searchResultsList.adapter
            if (currAdapter == null) {
                SearchResultsAdapter(
                    this, searchResults, binding.searchResultsList, searchedText,
                    onDeleted = { searchTextChanged(lastSearchedText, forceUpdate = true) },
                ) {
                    hideKeyboard()
                    Intent(this, ThreadActivity::class.java).apply {
                        putExtra(THREAD_ID, (it as SearchResult).threadId)
                        putExtra(THREAD_TITLE, it.title)
                        putExtra(SEARCHED_MESSAGE_ID, it.messageId)
                        startActivity(this)
                    }
                }.apply {
                    binding.searchResultsList.adapter = this
                }
            } else {
                (currAdapter as SearchResultsAdapter).updateItems(searchResults, searchedText)
            }
        }
    }

    private fun launchRecycleBin() {
        hideKeyboard()
        startActivity(Intent(applicationContext, RecycleBinConversationsActivity::class.java))
    }

    private fun launchArchivedConversations() {
        hideKeyboard()
        startActivity(Intent(applicationContext, ArchivedConversationsActivity::class.java))
    }

    private fun launchScheduledTexts() {
        hideKeyboard()
        startActivity(Intent(applicationContext, ScheduledTextsActivity::class.java))
    }

    private fun launchSettings() {
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    // This fork's own About page (credits Fossify Messages) instead of the Fossify Commons one.
    private fun launchAbout() {
        startActivity(Intent(applicationContext, AboutActivity::class.java))
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshConversations(@Suppress("unused") event: Events.RefreshConversations) {
        initMessenger()
    }

    private fun checkWhatsNewDialog() {
        arrayListOf<Release>().apply {
            checkWhatsNew(this, BuildConfig.VERSION_CODE)
        }
    }
}
