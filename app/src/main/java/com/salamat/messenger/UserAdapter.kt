package com.salamat.messenger

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView

class UserAdapter(
    private val onClick: (User) -> Unit
) : RecyclerView.Adapter<UserAdapter.Holder>() {

    private val items = mutableListOf<User>()

    fun submit(users: List<User>) {
        items.clear()
        items.addAll(users)
        notifyDataSetChanged()
    }

    fun setPresence(userId: String, online: Boolean) {
        items.forEachIndexed { index, user ->
            if (user.id == userId && user.online != online) {
                items[index] = user.copy(online = online)
                notifyItemChanged(index)
            }
        }
    }

    fun get(index: Int): User? = items.getOrNull(index)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_user, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val user = items[position]
        AvatarUtils.load(holder.avatar, user.name, user.avatar, 160)
        holder.name.text = user.name
        holder.username.text = user.handle
        holder.online.isVisible = user.online
        holder.itemView.setOnClickListener { onClick(user) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: ImageView = view.findViewById(R.id.ivAvatar)
        val online: ImageView = view.findViewById(R.id.ivOnline)
        val name: TextView = view.findViewById(R.id.tvName)
        val username: TextView = view.findViewById(R.id.tvUsername)
    }
}
