package com.salamat.messenger

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject

class ChatActivity : AppCompatActivity(), Realtime.Listener {

    private lateinit var session: Session
    private lateinit var partner: User
    private var conversationId: String? = null
    private var online = false
    private var typing = false
    private var uploading = false
    private var typingSent = false
    private var resumedOnce = false

    private lateinit var adapter: MessageAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var empty: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var dot: ImageView
    private lateinit var attach: ImageButton
    private lateinit var uploadProgress: LinearProgressIndicator

    private val handler = Handler(Looper.getMainLooper())
    private val stopTyping = Runnable {
        typingSent = false
        conversationId?.let { Realtime.sendTyping(it, false) }
    }
    private val hideTyping = Runnable {
        typing = false
        updateStatus()
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sendPicture(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        session = (application as SalamatApp).session

        val partnerId = intent.getStringExtra(EXTRA_ID).orEmpty()
        if (!session.isLoggedIn || partnerId.isBlank()) {
            finish()
            return
        }

        partner = User(
            id = partnerId,
            name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "Salamat" },
            username = intent.getStringExtra(EXTRA_USERNAME).orEmpty(),
            avatar = intent.getStringExtra(EXTRA_AVATAR),
            online = intent.getBooleanExtra(EXTRA_ONLINE, false)
        )
        online = partner.online

        setContentView(R.layout.activity_chat)
        Insets.top(findViewById(R.id.chatTopBar))
        Insets.bottom(findViewById(R.id.chatInputBar), includeKeyboard = true)

        bindViews()
        bindHeader()

        adapter = MessageAdapter()
        adapter.onMessageAction = { message -> showMessageActions(message) }
        recycler.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        recycler.adapter = adapter
        recycler.itemAnimator = null

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        findViewById<ImageButton>(R.id.btnSend).setOnClickListener { sendText() }
        attach.setOnClickListener { pickImage.launch("image/*") }

        input.doAfterTextChanged { text ->
            val id = conversationId ?: return@doAfterTextChanged
            if (text.isNullOrBlank()) {
                handler.removeCallbacks(stopTyping)
                if (typingSent) {
                    typingSent = false
                    Realtime.sendTyping(id, false)
                }
            } else {
                if (!typingSent) {
                    typingSent = true
                    Realtime.sendTyping(id, true)
                }
                handler.removeCallbacks(stopTyping)
                handler.postDelayed(stopTyping, 1600L)
            }
        }

        input.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN &&
                !event.isShiftPressed
            if (actionId == EditorInfo.IME_ACTION_SEND || enter) {
                sendText()
                true
            } else {
                false
            }
        }

        Realtime.connect()
        openConversation()
    }

    override fun onResume() {
        super.onResume()
        Realtime.addListener(this)
        if (resumedOnce && conversationId != null) {
            loadMessages(conversationId!!)
        }
        resumedOnce = true
    }

    override fun onPause() {
        Realtime.removeListener(this)
        handler.removeCallbacks(stopTyping)
        handler.removeCallbacks(hideTyping)
        super.onPause()
    }

    private fun bindViews() {
        recycler = findViewById(R.id.recyclerMessages)
        empty = findViewById(R.id.emptyMessages)
        input = findViewById(R.id.etMessage)
        status = findViewById(R.id.tvChatStatus)
        dot = findViewById(R.id.ivChatDot)
        attach = findViewById(R.id.btnAttach)
        uploadProgress = findViewById(R.id.uploadProgress)
    }

    private fun bindHeader() {
        findViewById<TextView>(R.id.tvChatName).text = partner.name
        AvatarUtils.load(findViewById(R.id.ivChatAvatar), partner.name, partner.avatar, 160)
        updateStatus()
    }

    private fun openConversation() {
        ApiClient.openConversation(partner.id, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (isFinishing || isDestroyed) return
                val conversation = body.optJSONObject("conversation")?.let {
                    Conversation.fromJson(it)
                }
                if (conversation == null) {
                    Toast.makeText(
                        this@ChatActivity,
                        R.string.chat_load_failed,
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return
                }
                conversationId = conversation.id
                partner = conversation.user
                online = conversation.user.online
                bindHeader()
                loadMessages(conversation.id)
            }

            override fun onError(message: String, code: Int) {
                if (isFinishing || isDestroyed) return
                if (code == 401) {
                    sessionExpired()
                    return
                }
                Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
                finish()
            }
        })
    }

    private fun loadMessages(id: String) {
        ApiClient.messages(id, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (isFinishing || isDestroyed) return
                val conversation = body.optJSONObject("conversation")?.let {
                    Conversation.fromJson(it)
                }
                if (conversation != null) {
                    partner = conversation.user
                    online = conversation.user.online
                    bindHeader()
                }
                adapter.submit(ApiClient.parseMessages(body))
                updateEmptyState()
                scrollToBottom()
                markRead()
            }

            override fun onError(message: String, code: Int) {
                if (isFinishing || isDestroyed) return
                if (code == 401) {
                    sessionExpired()
                } else {
                    Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun sendText() {
        val id = conversationId ?: return
        val text = input.text?.toString().orEmpty().trim()
        if (text.isBlank()) return

        handler.removeCallbacks(stopTyping)
        if (typingSent) {
            typingSent = false
            Realtime.sendTyping(id, false)
        }

        input.setText("")
        val localId = "local-${System.currentTimeMillis()}"
        val local = Message(
            id = localId,
            conversationId = id,
            senderId = session.userId,
            text = text,
            createdAtMs = System.currentTimeMillis(),
            pending = true
        )
        adapter.add(local)
        updateEmptyState()
        scrollToBottom()

        ApiClient.sendMessage(id, text, null, messageCallback(localId))
    }

    private fun sendPicture(uri: Uri) {
        val id = conversationId ?: return
        if (uploading) return
        uploading = true
        uploadProgress.isVisible = true
        attach.isEnabled = false
        val appContext = applicationContext

        Thread {
            try {
                val file = ImageUtils.prepare(appContext, uri)
                ApiClient.uploadImage(file, object : ApiCallback {
                    override fun onSuccess(body: JSONObject) {
                        if (isFinishing || isDestroyed) return
                        val url = body.optString("url")
                        if (url.isBlank()) {
                            finishUpload()
                            Toast.makeText(
                                this@ChatActivity,
                                R.string.image_send_failed,
                                Toast.LENGTH_LONG
                            ).show()
                            return
                        }
                        finishUpload()
                        sendImageMessage(url, file.absolutePath)
                    }

                    override fun onError(message: String, code: Int) {
                        if (isFinishing || isDestroyed) return
                        finishUpload()
                        if (code == 401) {
                            sessionExpired()
                        } else {
                            Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
                        }
                    }
                })
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        finishUpload()
                        Toast.makeText(
                            this@ChatActivity,
                            R.string.image_send_failed,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun sendImageMessage(url: String, localPath: String) {
        val id = conversationId ?: return
        val localId = "local-${System.currentTimeMillis()}"
        val local = Message(
            id = localId,
            conversationId = id,
            senderId = session.userId,
            text = "",
            image = localPath,
            createdAtMs = System.currentTimeMillis(),
            pending = true
        )
        adapter.add(local)
        updateEmptyState()
        scrollToBottom()

        ApiClient.sendMessage(id, "", url, messageCallback(localId))
    }

    private fun messageCallback(localId: String): ApiCallback = object : ApiCallback {
        override fun onSuccess(body: JSONObject) {
            if (isFinishing || isDestroyed) return
            val message = body.optJSONObject("message")?.let { Message.fromJson(it) } ?: return
            adapter.replaceLocal(localId, message)
            updateEmptyState()
            scrollToBottom()
        }

        override fun onError(message: String, code: Int) {
            if (isFinishing || isDestroyed) return
            adapter.markFailed(localId)
            if (code == 401) {
                sessionExpired()
            } else {
                Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun finishUpload() {
        uploading = false
        uploadProgress.isVisible = false
        attach.isEnabled = true
    }

    private fun markRead() {
        val id = conversationId ?: return
        ApiClient.markRead(id)
    }

    private fun updateEmptyState() {
        val isEmpty = adapter.itemCount == 0
        empty.isVisible = isEmpty
        recycler.isVisible = !isEmpty
    }

    private fun scrollToBottom() {
        recycler.post {
            if (adapter.itemCount > 0) {
                recycler.scrollToPosition(adapter.itemCount - 1)
            }
        }
    }

    private fun updateStatus() {
        val colorMint = ContextCompat.getColor(this, R.color.mint)
        val colorMuted = ContextCompat.getColor(this, R.color.text_muted)
        when {
            typing -> {
                status.setText(R.string.typing)
                status.setTextColor(colorMint)
            }
            online -> {
                status.setText(R.string.online)
                status.setTextColor(colorMint)
            }
            else -> {
                status.setText(R.string.offline)
                status.setTextColor(colorMuted)
            }
        }
        dot.isVisible = online
    }

    private fun sessionExpired() {
        session.clearAuth()
        Realtime.disconnect()
        Toast.makeText(this, R.string.session_expired, Toast.LENGTH_LONG).show()
        startActivity(
            Intent(this, AuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    override fun onMessage(message: Message, conversation: Conversation?) {
        val id = conversationId ?: return
        if (message.conversationId != id) return
        if (isFinishing || isDestroyed) return

        if (message.senderId == session.userId) {
            if (adapter.contains(message.id)) return
            val pendingId = adapter.pendingIdFor(message.text, message.image)
            if (pendingId != null) {
                adapter.replaceLocal(pendingId, message)
            } else {
                adapter.add(message)
            }
        } else {
            if (!adapter.add(message)) return
            markRead()
        }
        updateEmptyState()
        scrollToBottom()
    }

    override fun onMessageEdit(message: Message) {
        if (isFinishing || isDestroyed) return
        if (message.conversationId != conversationId) return
        adapter.update(message)
    }

    override fun onMessageDelete(conversationId: String, messageId: String, scope: String) {
        if (isFinishing || isDestroyed) return
        if (conversationId != this.conversationId) return
        if (scope == "me") {
            adapter.remove(messageId)
        } else {
            // delete-for-everyone: show tombstone
            adapter.find(messageId)?.let { existing ->
                adapter.update(existing.copy(deleted = true, text = "", image = null, editedAtMs = 0L))
            }
        }
        updateEmptyState()
    }

    /** Long-press actions. */
    private fun showMessageActions(message: Message) {
        if (message.pending || message.failed || message.deleted) return
        val conversationId = conversationId ?: return
        val isMine = message.senderId == session.userId
        val canEdit = canEditMessage(message)
        UiDialogs.showMessageActions(
            activity = this,
            canEdit = canEdit,
            canDeleteEveryone = isMine,
            onEdit = {
                UiDialogs.showEditMessageDialog(this, message.text) { newText ->
                    editMessage(conversationId, message.id, newText)
                }
            },
            onDeleteMe = { deleteMessage(conversationId, message.id, "me") },
            onDeleteEveryone = { deleteMessage(conversationId, message.id, "everyone") }
        )
    }

    private fun canEditMessage(message: Message): Boolean {
        if (message.senderId != session.userId) return false
        if (message.deleted || message.pending || message.failed) return false
        val age = System.currentTimeMillis() - message.createdAtMs
        return age in 0..EDIT_WINDOW_MS
    }

    private fun editMessage(conversationId: String, messageId: String, text: String) {
        ApiClient.editMessage(conversationId, messageId, text, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (isFinishing || isDestroyed) return
                body.optJSONObject("message")?.let { adapter.update(Message.fromJson(it)) }
            }
            override fun onError(message: String, code: Int) {
                if (isFinishing || isDestroyed) return
                if (code == 401) sessionExpired()
                else Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun deleteMessage(conversationId: String, messageId: String, scope: String) {
        ApiClient.deleteMessage(conversationId, messageId, scope, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (isFinishing || isDestroyed) return
                onMessageDelete(conversationId, messageId, scope)
            }
            override fun onError(message: String, code: Int) {
                if (isFinishing || isDestroyed) return
                if (code == 401) sessionExpired()
                else Toast.makeText(this@ChatActivity, message, Toast.LENGTH_LONG).show()
            }
        })
    }

    override fun onTyping(conversationId: String, userId: String, typing: Boolean) {
        if (conversationId != this.conversationId || userId != partner.id) return
        this.typing = typing
        updateStatus()
        handler.removeCallbacks(hideTyping)
        if (typing) handler.postDelayed(hideTyping, 2800L)
    }

    override fun onPresence(userId: String, online: Boolean) {
        if (userId != partner.id) return
        this.online = online
        updateStatus()
    }

    override fun onRead(conversationId: String, readAtMs: Long) {
        if (conversationId != this.conversationId) return
        adapter.markMineRead(readAtMs)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        /** Own messages can be edited within this window (15 minutes; user asked 1-15 min). */
        const val EDIT_WINDOW_MS = 15 * 60 * 1000L
        private const val EXTRA_ID = "partner_id"
        private const val EXTRA_NAME = "partner_name"
        private const val EXTRA_USERNAME = "partner_username"
        private const val EXTRA_AVATAR = "partner_avatar"
        private const val EXTRA_ONLINE = "partner_online"

        fun intent(context: Context, user: User): Intent {
            return Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_ID, user.id)
                .putExtra(EXTRA_NAME, user.name)
                .putExtra(EXTRA_USERNAME, user.username)
                .putExtra(EXTRA_AVATAR, user.avatar)
                .putExtra(EXTRA_ONLINE, user.online)
        }
    }
}
