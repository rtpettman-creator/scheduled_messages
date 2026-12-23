package org.fossify.messages.views

import android.content.Context
import android.text.InputFilter
import android.util.AttributeSet
import androidx.emoji2.viewsintegration.EmojiTextViewHelper
import org.fossify.commons.views.MyTextView

/**
 * MyTextView extends the platform TextView, so unlike AppCompat's it never uses EmojiCompat and shows
 * emoji newer than the phone's own font as empty boxes. This adds the same hooks AppCompatTextView has.
 */
class EmojiTextView : MyTextView {
    // Null while the superclass constructor runs, since that already calls the setters below.
    private var emojiHelper: EmojiTextViewHelper? = null

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(context, attrs, defStyle)

    init {
        // false: do nothing, rather than crash, on phones with no emoji font provider
        emojiHelper = EmojiTextViewHelper(this, false)
        filters = filters
        emojiHelper?.updateTransformationMethod()
        text = text
    }

    override fun setFilters(filters: Array<InputFilter>) {
        super.setFilters(emojiHelper?.getFilters(filters) ?: filters)
    }

    override fun setAllCaps(allCaps: Boolean) {
        super.setAllCaps(allCaps)
        emojiHelper?.setAllCaps(allCaps)
    }
}
