package org.fossify.messages.adapters

import android.annotation.SuppressLint
import android.util.TypedValue
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import com.bumptech.glide.Glide
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.highlightTextPart
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.setupViewBackground
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyRecyclerView
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.ItemSearchResultBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.deleteConversation
import org.fossify.messages.extensions.deleteMessage
import org.fossify.messages.extensions.moveMessageToRecycleBin
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.helpers.GroupAvatars
import org.fossify.messages.models.SearchResult

/** Search results. Long-press starts selecting (rows highlight) to delete several at once. */
class SearchResultsAdapter(
    activity: SimpleActivity,
    var searchResults: ArrayList<SearchResult>,
    recyclerView: MyRecyclerView,
    highlightText: String,
    private val onDeleted: () -> Unit = {},
    itemClick: (Any) -> Unit,
) : MyRecyclerViewAdapter(activity, recyclerView, itemClick) {

    private var fontSize = activity.getTextSize()
    private var textToHighlight = highlightText

    override fun getActionMenuId() = R.menu.cab_search_results

    override fun prepareActionMode(menu: Menu) {}

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) return
        when (id) {
            R.id.cab_delete -> askConfirmDelete()
            R.id.cab_select_all -> selectAll()
        }
    }

    override fun getSelectableItemCount() = searchResults.size

    override fun getIsItemSelectable(position: Int) = true

    override fun getItemSelectionKey(position: Int) = searchResults.getOrNull(position)?.hashCode()

    override fun getItemKeyPosition(key: Int) = searchResults.indexOfFirst { it.hashCode() == key }

    // Redraw so the selection highlight appears and clears.
    @SuppressLint("NotifyDataSetChanged")
    override fun onActionModeCreated() = notifyDataSetChanged()

    @SuppressLint("NotifyDataSetChanged")
    override fun onActionModeDestroyed() = notifyDataSetChanged()

    private fun selectedResults() = searchResults.filter { selectedKeys.contains(it.hashCode()) }

    private fun askConfirmDelete() {
        val selected = selectedResults()
        val conversations = selected.count { it.messageId == -1L }
        val messages = selected.size - conversations
        val parts = listOfNotNull(
            if (conversations > 0) "$conversations conversation${if (conversations == 1) "" else "s"}" else null,
            if (messages > 0) "$messages message${if (messages == 1) "" else "s"}" else null,
        )
        val notes = listOfNotNull(
            if (conversations > 0) "Deleting a conversation deletes all of its messages." else null,
            if (messages > 0 && activity.config.useRecycleBin) "Messages go to the Recycle bin." else null,
        )
        val question = "Delete ${parts.joinToString(" and ")}?" + notes.joinToString("") { "\n\n$it" }
        ConfirmationDialog(activity, question) {
            ensureBackgroundThread { deleteSelected(selected) }
        }
    }

    private fun deleteSelected(selected: List<SearchResult>) {
        val conversationIds = selected.filter { it.messageId == -1L }.map { it.threadId }.toSet()
        conversationIds.forEach {
            activity.deleteConversation(it)
            activity.notificationManager.cancel(it.hashCode())
        }
        // Messages in a conversation that was just deleted are already gone.
        val messages = selected.filter { it.messageId != -1L && it.threadId !in conversationIds }
        messages.forEach {
            if (activity.config.useRecycleBin) {
                activity.moveMessageToRecycleBin(it.messageId)
            } else {
                activity.deleteMessage(it.messageId, it.isMms)
            }
        }
        activity.updateLastConversationMessage(messages.map { it.threadId }.distinct())
        refreshMessages()
        refreshConversations()
        activity.runOnUiThread {
            finishActMode()
            onDeleted()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemSearchResultBinding.inflate(layoutInflater, parent, false)
        return createViewHolder(binding.root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val searchResult = searchResults[position]
        holder.bindView(searchResult, allowSingleClick = true, allowLongClick = true) { itemView, _ ->
            setupView(itemView, searchResult)
        }
        bindViewHolder(holder)
    }

    override fun getItemCount() = searchResults.size

    fun updateItems(newItems: ArrayList<SearchResult>, highlightText: String = "") {
        if (newItems.hashCode() != searchResults.hashCode()) {
            searchResults = newItems.clone() as ArrayList<SearchResult>
            textToHighlight = highlightText
            notifyDataSetChanged()
        } else if (textToHighlight != highlightText) {
            textToHighlight = highlightText
            notifyDataSetChanged()
        }
    }

    private fun setupView(view: View, searchResult: SearchResult) {
        ItemSearchResultBinding.bind(view).apply {
            // Same highlight as the main conversation list when selected.
            root.setupViewBackground(activity)
            root.isSelected = selectedKeys.contains(searchResult.hashCode())

            searchResultTitle.apply {
                text = searchResult.title.highlightTextPart(textToHighlight, properPrimaryColor)
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 1.2f)
            }

            searchResultSnippet.apply {
                text = searchResult.snippet.highlightTextPart(textToHighlight, properPrimaryColor)
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.9f)
            }

            searchResultDate.apply {
                text = searchResult.date
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.8f)
            }

            SimpleContactsHelper(activity).loadContactImage(
                path = GroupAvatars.path(activity, searchResult.threadId) ?: searchResult.photoUri,
                imageView = searchResultImage,
                placeholderName = searchResult.title
            )
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed && !activity.isFinishing) {
            val binding = ItemSearchResultBinding.bind(holder.itemView)
            Glide.with(activity).clear(binding.searchResultImage)
        }
    }
}
