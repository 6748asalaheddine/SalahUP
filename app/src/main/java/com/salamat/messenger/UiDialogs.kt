package com.salamat.messenger

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.text.InputType
import android.view.LayoutInflater

import android.widget.ImageView
import androidx.appcompat.app.AlertDialog
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

object UiDialogs {

    fun showNameDialog(activity: Activity, current: String, onSave: (String) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_input, null)
        val til = view.findViewById<TextInputLayout>(R.id.tilDialogInput)
        val input = view.findViewById<TextInputEditText>(R.id.etDialogInput)
        til.hint = activity.getString(R.string.dialog_edit_name)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        input.setText(current)
        input.setSelection(input.text?.length ?: 0)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.edit_name)
            .setView(view)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text?.toString().orEmpty().trim()
                if (value.isBlank()) {
                    til.error = activity.getString(R.string.missing_fields)
                    return@setOnClickListener
                }
                if (value.length > 40) {
                    til.error = activity.getString(R.string.error_generic)
                    return@setOnClickListener
                }
                dialog.dismiss()
                onSave(value)
            }
        }
        dialog.show()
    }

    fun showEditMessageDialog(activity: Activity, current: String, onSave: (String) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_input, null)
        val til = view.findViewById<TextInputLayout>(R.id.tilDialogInput)
        val input = view.findViewById<TextInputEditText>(R.id.etDialogInput)
        til.hint = activity.getString(R.string.edit_message)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setText(current)
        input.setSelection(input.text?.length ?: 0)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.edit_message)
            .setView(view)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text?.toString().orEmpty().trim()
                if (value.isBlank()) {
                    til.error = activity.getString(R.string.missing_fields)
                    return@setOnClickListener
                }
                dialog.dismiss()
                onSave(value)
            }
        }
        dialog.show()
    }

    /** Long-press message actions: edit (own, within window), delete for me, delete for everyone. */
    fun showMessageActions(
        activity: Activity,
        canEdit: Boolean,
        canDeleteEveryone: Boolean,
        onEdit: () -> Unit,
        onDeleteMe: () -> Unit,
        onDeleteEveryone: () -> Unit
    ) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        if (canEdit) {
            labels.add(activity.getString(R.string.edit_message))
            actions.add { onEdit() }
        }
        labels.add(activity.getString(R.string.delete_for_me))
        actions.add { onDeleteMe() }
        if (canDeleteEveryone) {
            labels.add(activity.getString(R.string.delete_for_everyone))
            actions.add { onDeleteEveryone() }
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.message_actions)
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showImage(context: Context, image: String?) {
        val url = ApiClient.absolute(image) ?: return
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(R.layout.dialog_image)
        val view = dialog.findViewById<ImageView>(R.id.ivDialogImage)
        Glide.with(context).load(url).into(view)
        view.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }
}
