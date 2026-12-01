package com.salamat.messenger

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import org.json.JSONObject

class ChatsFragment : Fragment(), Realtime.Listener {

    private lateinit var adapter: ConversationAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var empty: LinearLayout
    private var refreshing = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_chats, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter = ConversationAdapter { conversation -> openChat(conversation.user) }
        recycler = view.findViewById(R.id.recyclerChats)
        empty = view.findViewById(R.id.emptyChats)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        recycler.itemAnimator = null

        view.findViewById<MaterialButton>(R.id.btnEmptySearch).setOnClickListener {
            (activity as? MainActivity)?.selectTab(R.id.nav_search)
        }
    }

    override fun onResume() {
        super.onResume()
        Realtime.addListener(this)
        refresh()
    }

    override fun onPause() {
        Realtime.removeListener(this)
        super.onPause()
    }

    private fun refresh() {
        if (refreshing || !isAdded) return
        refreshing = true
        ApiClient.conversations(object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                refreshing = false
                if (!isAdded) return
                adapter.submit(ApiClient.parseConversations(body))
                updateEmptyState()
            }

            override fun onError(message: String, code: Int) {
                refreshing = false
                if (!isAdded) return
                if (code == 401) {
                    (activity as? MainActivity)?.sessionExpired()
                    return
                }
                updateEmptyState()
                if (adapter.itemCount == 0) {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun updateEmptyState() {
        val isEmpty = adapter.itemCount == 0
        empty.isVisible = isEmpty
        recycler.isVisible = !isEmpty
    }

    private fun openChat(user: User) {
        startActivity(ChatActivity.intent(requireContext(), user))
    }

    override fun onMessage(message: Message, conversation: Conversation?) {
        if (!isAdded) return
        if (conversation != null) {
            adapter.upsert(conversation)
            updateEmptyState()
        }
    }

    override fun onConversation(conversation: Conversation) {
        if (!isAdded) return
        adapter.upsert(conversation)
        updateEmptyState()
    }

    override fun onPresence(userId: String, online: Boolean) {
        if (isAdded) adapter.setPresence(userId, online)
    }
}
