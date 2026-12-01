package com.salamat.messenger

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject

class SearchFragment : Fragment(), Realtime.Listener {

    private lateinit var adapter: UserAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var empty: LinearLayout
    private lateinit var emptyTitle: TextView
    private lateinit var emptySub: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var searchInput: EditText

    private val handler = Handler(Looper.getMainLooper())
    private var query = ""
    private var generation = 0

    private val runSearch = Runnable { performSearch(query) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_search, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter = UserAdapter { user -> openChat(user) }
        recycler = view.findViewById(R.id.recyclerResults)
        empty = view.findViewById(R.id.searchEmpty)
        emptyTitle = view.findViewById(R.id.tvSearchEmptyTitle)
        emptySub = view.findViewById(R.id.tvSearchEmptySub)
        progress = view.findViewById(R.id.searchProgress)
        searchInput = view.findViewById(R.id.etSearch)

        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        recycler.itemAnimator = null

        showPrompt()

        searchInput.doAfterTextChanged { text ->
            val value = text?.toString()?.trim().orEmpty()
            if (value == query) return@doAfterTextChanged
            query = value
            handler.removeCallbacks(runSearch)
            if (query.isBlank()) {
                adapter.submit(emptyList())
                progress.isVisible = false
                showPrompt()
            } else {
                handler.postDelayed(runSearch, 320)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Realtime.addListener(this)
        if (query.isNotBlank()) performSearch(query)
    }

    override fun onPause() {
        handler.removeCallbacks(runSearch)
        Realtime.removeListener(this)
        super.onPause()
    }

    private fun performSearch(value: String) {
        if (!isAdded || value.isBlank()) return
        val current = ++generation
        progress.isVisible = true
        ApiClient.search(value, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (!isAdded || current != generation) return
                progress.isVisible = false
                val users = ApiClient.parseUsers(body)
                adapter.submit(users)
                renderResultState(users.isEmpty())
            }

            override fun onError(message: String, code: Int) {
                if (!isAdded || current != generation) return
                progress.isVisible = false
                if (code == 401) {
                    (activity as? MainActivity)?.sessionExpired()
                    return
                }
                adapter.submit(emptyList())
                empty.isVisible = true
                emptyTitle.setText(R.string.search_failed)
                emptySub.text = message
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun renderResultState(isEmpty: Boolean) {
        empty.isVisible = isEmpty
        recycler.isVisible = !isEmpty
        if (isEmpty) {
            emptyTitle.setText(R.string.no_results)
            emptySub.setText(R.string.no_results_sub)
        }
    }

    private fun showPrompt() {
        empty.isVisible = true
        recycler.isVisible = false
        emptyTitle.setText(R.string.search_prompt_title)
        emptySub.setText(R.string.search_prompt_sub)
    }

    private fun openChat(user: User) {
        startActivity(ChatActivity.intent(requireContext(), user))
    }

    override fun onPresence(userId: String, online: Boolean) {
        if (isAdded) adapter.setPresence(userId, online)
    }

    override fun onDestroyView() {
        handler.removeCallbacks(runSearch)
        super.onDestroyView()
    }
}
