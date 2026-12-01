package com.salamat.messenger

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView

class ConversationAdapter(
    private val onClick: (Conversation) -> Unit
) : RecyclerView.Adapter<ConversationAdapter.Holder>() {

    private val items = mutableListOf<Conversation>()

    fun submit(conversations: List<Conversation>) {
        items.clear()
        items.addAll(conversations)
        notifyDataSetChanged()
    }

    fun upsert(conversation: Conversation) {
        val index = items.indexOfFirst { it.id == conversation.id }
        if (index >= 0) {
            items.removeAt(index)
            items.add(0, conversation)
            if (index != 0) {
                notifyItemMoved(index, 0)
                notifyItemChanged(0)
            } else {
                notifyItemChanged(0)
            }
        } else {
            items.add(0, conversation)
            notifyItemInserted(0)
        }
    }

    fun setPresence(userId: String, online: Boolean) {
        items.forEachIndexed { index, conversation ->
            if (conversation.user.id == userId && conversation.user.online != online) {
                items[index] = conversation.copy(user = conversation.user.copy(online = online))
                notifyItemChanged(index)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_conversation, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val conversation = items[position]
        val context = holder.itemView.context
        val user = conversation.user
        val last = conversation.lastMessage
        val myId = SalamatApp.instance.session.userId

        AvatarUtils.load(holder.avatar, user.name, user.avatar, 180)
        holder.name.text = user.name
        holder.online.isVisible = user.online
        holder.time.isVisible = last != null
        holder.time.text = if (last != null) TimeUtils.conversationTime(last.createdAtMs) else ""

        val preview = when {
            last == null -> context.getString(R.string.start_chat_preview)
            !last.image.isNullOrBlank() && last.text.isBlank() -> context.getString(R.string.photo_label)
            !last.image.isNullOrBlank() -> "📷  ${last.text}"
            else -> last.text
        }
        holder.preview.text = if (last != null && last.senderId == myId) {
            context.getString(R.string.you_prefix, preview)
        } else {
            preview
        }

        holder.unread.isVisible = conversation.unread > 0
        holder.unread.text = if (conversation.unread > 99) "99+" else conversation.unread.toString()
        holder.preview.setTextColor(
            ContextCompat.getColor(
                context,
                if (conversation.unread > 0) R.color.text_primary else R.color.text_secondary
            )
        )

        holder.itemView.setOnClickListener {
            if (holder.bindingAdapterPosition != RecyclerView.NO_POSITION) {
                onClick(items[holder.bindingAdapterPosition])
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: ImageView = view.findViewById(R.id.ivAvatar)
        val online: ImageView = view.findViewById(R.id.ivOnline)
        val name: TextView = view.findViewById(R.id.tvName)
        val preview: TextView = view.findViewById(R.id.tvPreview)
        val time: TextView = view.findViewById(R.id.tvTime)
        val unread: TextView = view.findViewById(R.id.tvUnread)
    }
}
