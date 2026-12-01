package com.salamat.messenger

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var session: Session
    private lateinit var bottomNav: BottomNavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        session = (application as SalamatApp).session
        if (!session.isLoggedIn) {
            openAuth()
            return
        }

        setContentView(R.layout.activity_main)
        Insets.top(findViewById(R.id.mainTopBar))
        Insets.bottom(findViewById(R.id.bottomNav))

        bottomNav = findViewById(R.id.bottomNav)
        bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }

        Realtime.connect()

        if (savedInstanceState == null) {
            bottomNav.selectedItemId = R.id.nav_chats
        }
    }

    override fun onResume() {
        super.onResume()
        if (::session.isInitialized && !session.isLoggedIn) {
            openAuth()
        }
    }

    fun selectTab(itemId: Int) {
        if (bottomNav.selectedItemId == itemId) {
            showTab(itemId)
        } else {
            bottomNav.selectedItemId = itemId
        }
    }

    fun sessionExpired() {
        session.clearAuth()
        Realtime.disconnect()
        Toast.makeText(this, R.string.session_expired, Toast.LENGTH_LONG).show()
        openAuth()
    }

    private fun showTab(itemId: Int) {
        val fragment = when (itemId) {
            R.id.nav_search -> SearchFragment()
            R.id.nav_profile -> ProfileFragment()
            else -> ChatsFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }

    private fun openAuth() {
        startActivity(
            Intent(this, AuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
