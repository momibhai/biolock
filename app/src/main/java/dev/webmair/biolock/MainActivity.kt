package dev.webmair.biolock

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import dev.webmair.biolock.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // Flow control: are we registering or logging in right now?
    private enum class Flow { NONE, REGISTER, LOGIN }
    private var flow = Flow.NONE
    private var pendingEmbedding: FloatArray? = null

    private val faceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val embedding = result.data?.getFloatArrayExtra(FaceActivity.EXTRA_EMBEDDING)
            if (embedding == null) {
                toast("Face capture failed, please try again")
            } else {
                onFaceCaptured(embedding)
            }
        } else {
            val err = result.data?.getStringExtra("error")
            toast(err ?: "Face scan cancelled")
        }
    }

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchFace()
        else toast("Camera permission is needed to scan your face")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.registerButton.setOnClickListener { startFlow(Flow.REGISTER) }
        binding.loginButton.setOnClickListener { startFlow(Flow.LOGIN) }
        binding.resetButton.setOnClickListener { confirmReset() }
        binding.helpButton.setOnClickListener {
            startActivity(Intent(this, HelpActivity::class.java))
        }

        // Show the picture guide the first time the app is opened.
        val prefs = getSharedPreferences("biolock_ui", MODE_PRIVATE)
        if (!prefs.getBoolean("seen_help", false)) {
            prefs.edit().putBoolean("seen_help", true).apply()
            startActivity(Intent(this, HelpActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val registered = Store.isRegistered(this)
        val fp = BiometricHelper.status(this)
        val sb = StringBuilder()
        sb.append(if (registered) "✅ You are registered.\n" else "ℹ️ Not registered yet. Tap Register to begin.\n")
        sb.append(
            when (fp) {
                BiometricHelper.Status.Ready -> "✅ Fingerprint sensor ready."
                BiometricHelper.Status.NoneEnrolled -> "⚠️ No fingerprint saved on this phone. Add one in Settings → Security → Fingerprint."
                BiometricHelper.Status.NoHardware -> "⚠️ No fingerprint sensor found on this phone."
                else -> "⚠️ Fingerprint not available right now."
            }
        )
        binding.statusView.text = sb.toString()
        binding.loginButton.isEnabled = registered
    }

    private fun startFlow(which: Flow) {
        if (which == Flow.LOGIN && !Store.isRegistered(this)) {
            toast("Please register first")
            return
        }
        flow = which
        val msg = if (which == Flow.REGISTER)
            "To register:\n\n• Good light on your face\n• Remove glasses, cap or mask\n• Look straight at the camera\n• Hold still for a moment\n\nThen scan the SAME finger you will use to log in."
        else
            "To log in:\n\n• Same lighting and angle as registration\n• Look straight at the camera\n• Then use the SAME finger you registered with."

        AlertDialog.Builder(this)
            .setTitle(if (which == Flow.REGISTER) "Register" else "Login")
            .setMessage(msg)
            .setPositiveButton("Start") { _, _ -> ensureCameraThenFace() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ensureCameraThenFace() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            launchFace()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchFace() {
        val title = if (flow == Flow.REGISTER) "Register — scan your face" else "Login — scan your face"
        val intent = Intent(this, FaceActivity::class.java)
            .putExtra(FaceActivity.EXTRA_TITLE, title)
        faceLauncher.launch(intent)
    }

    private fun onFaceCaptured(embedding: FloatArray) {
        when (flow) {
            Flow.REGISTER -> {
                pendingEmbedding = embedding
                // Confirm identity with the real fingerprint sensor, then save.
                promptFingerprint(
                    "Register fingerprint",
                    "Touch the fingerprint sensor to finish registration"
                ) {
                    Store.saveFace(this, embedding)
                    pendingEmbedding = null
                    refreshStatus()
                    showResult(true, "Registration complete!\nYou can now log in with your face and finger.")
                }
            }
            Flow.LOGIN -> {
                val saved = Store.loadFace(this)
                if (saved == null) {
                    toast("No registered face found")
                    return
                }
                val score = cosineSimilarity(embedding, saved)
                if (score >= FaceNet.MATCH_THRESHOLD) {
                    promptFingerprint(
                        "Confirm fingerprint",
                        "Touch the sensor with your registered finger"
                    ) {
                        showResult(true, "Login successful ✅\nFace match: ${pct(score)}%")
                    }
                } else {
                    showResult(false, "Face did not match ❌\nThis does not look like the registered person.\n(Match: ${pct(score)}%)")
                }
            }
            Flow.NONE -> {}
        }
    }

    private fun promptFingerprint(title: String, subtitle: String, onOk: () -> Unit) {
        when (BiometricHelper.status(this)) {
            BiometricHelper.Status.Ready -> BiometricHelper.prompt(
                this, title, subtitle,
                onSuccess = onOk,
                onError = { msg -> showResult(false, "Fingerprint failed: $msg") }
            )
            BiometricHelper.Status.NoneEnrolled ->
                showResult(false, "No fingerprint saved on this phone.\nAdd one in Settings → Security → Fingerprint, then try again.")
            else ->
                showResult(false, "Fingerprint sensor not available on this phone.")
        }
    }

    private fun showResult(ok: Boolean, message: String) {
        AlertDialog.Builder(this)
            .setTitle(if (ok) "Success" else "Try again")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset")
            .setMessage("Delete your registered face from this phone?")
            .setPositiveButton("Delete") { _, _ ->
                Store.clear(this)
                refreshStatus()
                toast("Your data was deleted")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pct(score: Float): Int = (score * 100).toInt().coerceIn(0, 100)

    private fun toast(msg: String) =
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
}
