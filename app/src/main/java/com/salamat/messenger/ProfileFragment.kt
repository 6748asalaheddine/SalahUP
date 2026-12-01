package com.salamat.messenger

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject

class ProfileFragment : Fragment() {

    private lateinit var session: Session
    private lateinit var avatar: ImageView
    private lateinit var name: TextView
    private lateinit var username: TextView
    private lateinit var email: TextView
    private lateinit var changePhoto: MaterialButton

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && isAdded) uploadAvatar(uri)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_profile, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        session = (requireActivity().application as SalamatApp).session

        avatar = view.findViewById(R.id.ivProfileAvatar)
        name = view.findViewById(R.id.tvProfileName)
        username = view.findViewById(R.id.tvProfileUsername)
        email = view.findViewById(R.id.tvProfileEmail)
        changePhoto = view.findViewById(R.id.btnChangePhoto)

        bindProfile()

        changePhoto.setOnClickListener {
            pickPhoto.launch("image/*")
        }

        view.findViewById<MaterialButton>(R.id.btnEditName).setOnClickListener {
            UiDialogs.showNameDialog(requireActivity(), session.name) { value ->
                saveName(value)
            }
        }

        view.findViewById<View>(R.id.rowLogout).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.logout)
                .setMessage(R.string.logout_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.logout) { _, _ ->
                    session.clearAuth()
                    Realtime.disconnect()
                    goToAuth()
                }
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        bindProfile()
        refreshProfile()
    }

    private fun bindProfile() {
        if (!isAdded) return
        val user = session.currentUser()
        name.text = user.name
        username.text = user.handle
        email.text = user.email.orEmpty()
        email.isVisible = !user.email.isNullOrBlank()
        AvatarUtils.load(avatar, user.name, user.avatar, 280)
    }

    private fun refreshProfile() {
        if (!session.isLoggedIn) return
        ApiClient.me(object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (!isAdded) return
                body.optJSONObject("user")?.let {
                    session.updateUser(User.fromJson(it))
                    bindProfile()
                }
            }

            override fun onError(message: String, code: Int) {
                if (code == 401 && isAdded) {
                    (activity as? MainActivity)?.sessionExpired()
                }
            }
        })
    }

    private fun saveName(value: String) {
        ApiClient.updateName(value, object : ApiCallback {
            override fun onSuccess(body: JSONObject) {
                if (!isAdded) return
                body.optJSONObject("user")?.let {
                    session.updateUser(User.fromJson(it))
                    bindProfile()
                }
                Toast.makeText(requireContext(), R.string.profile_updated, Toast.LENGTH_SHORT).show()
            }

            override fun onError(message: String, code: Int) {
                if (!isAdded) return
                if (code == 401) {
                    (activity as? MainActivity)?.sessionExpired()
                } else {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun uploadAvatar(uri: android.net.Uri) {
        if (!isAdded) return
        val appContext = requireContext().applicationContext
        changePhoto.isEnabled = false
        changePhoto.setText(R.string.uploading)
        Thread {
            try {
                val file = ImageUtils.prepare(appContext, uri)
                ApiClient.uploadAvatar(file, object : ApiCallback {
                    override fun onSuccess(body: JSONObject) {
                        if (!isAdded) return
                        body.optJSONObject("user")?.let {
                            session.updateUser(User.fromJson(it))
                            bindProfile()
                        }
                        resetPhotoButton()
                        Toast.makeText(requireContext(), R.string.profile_updated, Toast.LENGTH_SHORT)
                            .show()
                    }

                    override fun onError(message: String, code: Int) {
                        if (!isAdded) return
                        resetPhotoButton()
                        if (code == 401) {
                            (activity as? MainActivity)?.sessionExpired()
                        } else {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                        }
                    }
                })
            } catch (_: Exception) {
                activity?.runOnUiThread {
                    if (isAdded) {
                        resetPhotoButton()
                        Toast.makeText(requireContext(), R.string.avatar_upload_failed, Toast.LENGTH_LONG)
                            .show()
                    }
                }
            }
        }.start()
    }

    private fun resetPhotoButton() {
        changePhoto.isEnabled = true
        changePhoto.setText(R.string.change_photo)
    }

    private fun goToAuth() {
        startActivity(
            Intent(requireContext(), AuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        requireActivity().finish()
    }
}
