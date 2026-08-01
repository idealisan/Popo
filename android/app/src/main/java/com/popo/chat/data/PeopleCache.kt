package com.popo.chat.data

import android.content.Context

/**
 * Distributed people info cache - mirrors web PeopleCache (contacts.js).
 * Stores latest name/tag for every sender seen, keyed by cardUuid and inboxUuid.
 * Updated on every incoming message; used for display-name resolution.
 */
class PeopleCache(private val context: Context) {

    private val byCard = HashMap<String, PeopleCacheStore.Entry>()
    private val byInbox = HashMap<String, PeopleCacheStore.Entry>()

    init {
        val (c, i) = PeopleCacheStore.load(context)
        byCard.putAll(c)
        byInbox.putAll(i)
    }

    fun update(senderCard: String, senderInbox: String, senderName: String, senderTag: String) {
        var changed = false
        if (senderCard.isNotBlank()) {
            val existing = byCard[senderCard]
            if (existing == null || existing.name != senderName || existing.tag != senderTag) {
                byCard[senderCard] = PeopleCacheStore.Entry(
                    name = senderName.ifBlank { existing?.name ?: "Unknown" },
                    tag = senderTag.ifBlank { existing?.tag ?: "" },
                    inboxUuid = senderInbox.ifBlank { existing?.inboxUuid ?: "" },
                    cardUuid = senderCard
                )
                changed = true
            }
            if (senderInbox.isNotBlank() &&
                (byInbox[senderInbox] == null || byInbox[senderInbox]!!.cardUuid != senderCard)
            ) {
                byInbox[senderInbox] = PeopleCacheStore.Entry(
                    name = senderName.ifBlank { "Unknown" },
                    tag = senderTag,
                    inboxUuid = senderInbox,
                    cardUuid = senderCard
                )
                changed = true
            }
        } else if (senderInbox.isNotBlank()) {
            val existing = byInbox[senderInbox]
            if (existing == null || existing.name != senderName || existing.tag != senderTag) {
                byInbox[senderInbox] = PeopleCacheStore.Entry(
                    name = senderName.ifBlank { existing?.name ?: "Unknown" },
                    tag = senderTag.ifBlank { existing?.tag ?: "" },
                    inboxUuid = senderInbox,
                    cardUuid = ""
                )
                changed = true
            }
        }
        if (changed) save()
    }

    fun getDisplayName(senderCard: String, senderInbox: String): String? {
        val name = getName(senderCard, senderInbox) ?: return null
        val tag = getTag(senderCard, senderInbox)
        return if (!tag.isNullOrBlank()) "$name [#$tag]" else name
    }

    fun getName(senderCard: String, senderInbox: String): String? {
        if (senderCard.isNotBlank()) byCard[senderCard]?.let { return it.name }
        if (senderInbox.isNotBlank()) byInbox[senderInbox]?.let { return it.name }
        return null
    }

    fun getTag(senderCard: String, senderInbox: String): String? {
        if (senderCard.isNotBlank()) byCard[senderCard]?.let { return it.tag }
        if (senderInbox.isNotBlank()) byInbox[senderInbox]?.let { return it.tag }
        return null
    }

    private fun save() {
        PeopleCacheStore.save(context, byCard, byInbox)
    }
}
