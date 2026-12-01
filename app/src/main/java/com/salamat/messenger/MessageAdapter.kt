package com.salamat.messenger

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.imageview.ShapeableImageView
import java.io.File

class MessageAdapter : RecyclerView.Adapter<MessageAdapter.Holder>() {

    private val items = mutableListOf<Message>()

    fun submit(messages: List<Message>) {
        items.clear()
        items.addAll(messages.sortedBy { it.createdAtMs })
        notifyDataSetChanged()
    }

    fun add(message: Message): Boolean {
        if (items.any { it.id == message.id }) return false
        items.add(message)
        notifyItemInserted(items.lastIndex)
        return true
    }

    fun contains(id: String): Boolean = items.any { it.id == id }

    fun update(message: Message) {
        val index = items.indexOfFirst { it.id == message.id }
        if (index >= 0) {
            items[index] = message
            notifyItemChanged(index)
        }
    }

    fun remove(messageId: String) {
        val index = items.indexOfFirst { it.id == messageId }
        if (index >= 0) {
            items.removeAt(index)
            notifyItemRemoved(index)
        }
    }

    fun find(messageId: String): Message? = items.firstOrNull { it.id == messageId }

    /** Long-press handler for edit/delete actions. */
    var onMessageAction: ((Message) -> Unit)? = null

    fun pendingIdFor(text: String, image: String?): String? {
        return items.lastOrNull { message ->
            message.pending && if (text.isNotBlank()) {
                message.text == text
            } else {
                !image.isNullOrBlank() && !message.image.isNullOrBlank()
            }
        }?.id
    }

    fun replaceLocal(localId: String, message: Message) {
        val existing = items.indexOfFirst { it.id == message.id }
        val local = items.indexOfFirst { it.id == localId }
        if (existing >= 0) {
            if (local >= 0) {
                items.removeAt(local)
                notifyItemRemoved(local)
            }
            return
        }
        if (local >= 0) {
            items[local] = message
            notifyItemChanged(local)
        } else {
            items.add(message)
            notifyItemInserted(items.lastIndex)
        }
    }

    fun markFailed(localId: String) {
        val index = items.indexOfFirst { it.id == localId }
        if (index >= 0) {
            items[index] = items[index].copy(pending = false, failed = true)
            notifyItemChanged(index)
        }
    }

    fun markMineRead(readAtMs: Long) {
        val myId = SalamatApp.instance.session.userId
        var changed = false
        for (index in items.indices) {
            val message = items[index]
            if (message.senderId == myId && message.readAtMs == 0L && !message.pending) {
                items[index] = message.copy(readAtMs = readAtMs)
                changed = true
            }
        }
        if (changed) notifyDataSetChanged()
    }

    fun lastMessage(): Message? = items.lastOrNull()

    override fun getItemViewType(position: Int): Int {
        return if (items[position].senderId == SalamatApp.instance.session.userId) VIEW_OUT else VIEW_IN
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = if (viewType == VIEW_OUT) R.layout.item_message_out else R.layout.item_message_in
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val message = items[position]
        val context = holder.itemView.context

        holder.time.text = TimeUtils.clock(message.createdAtMs)

        val image = message.image
        if (message.deleted) {
            holder.message.isVisible = true
            holder.message.text = context.getString(R.string.message_deleted)
            holder.image.isVisible = false
            holder.image.setOnClickListener(null)
            Glide.with(holder.image).clear(holder.image)
            val status = holder.status
            if (status != null) { status.isVisible = false; holder.check?.isVisible = false }
            holder.itemView.setOnLongClickListener(null)
            return
        }

        val text = message.text.trim()
        val editedLabel = message.edited && !message.pending && !message.failed
        holder.message.isVisible = text.isNotBlank() || editedLabel
        holder.message.text = text
        if (editedLabel) {
            holder.message.text = if (text.isNotBlank()) {
                "$text  ·  ${context.getString(R.string.edited)}"
            } else {
                context.getString(R.string.edited)
            }
        }

        holder.itemView.setOnLongClickListener {
            onMessageAction?.invoke(message)
            true
        }

        if (image.isNullOrBlank()) {
            holder.image.isVisible = false
            holder.image.setOnClickListener(null)
            Glide.with(holder.image).clear(holder.image)
        } else {
            holder.image.isVisible = true
            val model: Any = if (message.pending && image.startsWith("/")) {
                File(image)
            } else {
                ApiClient.absolute(image) ?: image
            }
            Glide.with(holder.image)
                .load(model)
                .centerCrop()
                .into(holder.image)
            holder.image.setOnClickListener {
                if (!message.pending && !message.failed) {
                    UiDialogs.showImage(context, message.image)
                }
            }
        }

        val status = holder.status ?: return
        val check = holder.check
        when {
            message.failed -> {
                status.isVisible = true
                status.text = context.getString(R.string.not_sent)
                status.setTextColor(ContextCompat.getColor(context, R.color.danger))
                check?.isVisible = false
            }
            message.pending -> {
                status.isVisible = true
                status.text = context.getString(R.string.sending)
                status.setTextColor(Color.parseColor("#E6ECFF"))
                check?.isVisible = false
            }
            message.readAtMs > 0L -> {
                status.isVisible = true
                status.text = context.getString(R.string.seen)
                status.setTextColor(Color.parseColor("#E6ECFF"))
                check?.isVisible = true
            }
            else -> {
                status.isVisible = false
                check?.isVisible = true
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val message: TextView = view.findViewById(R.id.tvMessage)
        val time: TextView = view.findViewById(R.id.tvTime)
        val image: ShapeableImageView = view.findViewById(R.id.ivMessageImage)
        val status: TextView? = view.findViewById(R.id.tvMessageStatus)
        val check: ImageView? = view.findViewById(R.id.ivCheck)
    }

    companion object {
        private const val VIEW_IN = 0
        private const val VIEW_OUT = 1
    }
}
