package com.hejitech.folio.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** Text to paste into an agent's chat so it finds an artifact and knows what to do with it. */
enum class AgentCopyAction(val label: String, val copiedToast: String, val isPrompt: Boolean) {
    LINK("Copy link", "Link copied", false),
    TITLE("Copy title", "Title copied", false),
    SLUG("Copy ID", "ID copied", false),
    IMPROVE("Ask to improve it", "Copied: paste it to your agent", true),
    COMMENTS("Ask to work through the comments", "Copied: paste it to your agent", true),
    SUGGESTIONS("Ask to review the suggestions", "Copied: paste it to your agent", true);

    fun text(title: String, slug: String, url: String): String {
        val ref = "the Folio artifact \"$title\" ($url)"
        return when (this) {
            LINK -> url
            TITLE -> title
            SLUG -> slug
            IMPROVE -> "Open $ref and improve it. Save your changes as a new version and tell me what you changed."
            COMMENTS -> "Read the open comments on $ref. Make the changes they ask for, reply to each comment with what you did, and resolve the ones you've addressed."
            SUGGESTIONS -> "Review the open suggestions on $ref. Accept the ones that make it better, and reject the others with a short reason."
        }
    }
}

fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
