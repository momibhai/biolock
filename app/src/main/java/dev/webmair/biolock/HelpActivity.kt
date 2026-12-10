package dev.webmair.biolock

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import dev.webmair.biolock.databinding.ActivityHelpBinding

/** A simple picture guide so anyone can understand how to register and log in. */
class HelpActivity : AppCompatActivity() {

    private data class Step(val image: Int, val title: String, val body: String)

    private val steps = listOf(
        Step(R.drawable.guide_light,
            "1. Good light",
            "Sit where there is good light on your face. Avoid strong light behind you."),
        Step(R.drawable.guide_noglasses,
            "2. Remove glasses, cap or mask",
            "When you register, take off glasses, cap, or mask so the camera sees your real face. Log in the same way."),
        Step(R.drawable.guide_facecircle,
            "3. Face the camera straight",
            "Hold the phone at eye level and look straight into the front camera."),
        Step(R.drawable.guide_oneface,
            "4. Only your face",
            "Make sure only one face (yours) is in the picture. If someone else is behind you, move away."),
        Step(R.drawable.guide_still,
            "5. Follow the circle",
            "Fit your face in the oval. Follow the prompts: move closer or back, look straight. Then slowly turn your head to one side and the other (a quick liveness check), look straight, and hold still — it captures automatically."),
        Step(R.drawable.guide_samefinger,
            "6. Use the SAME finger",
            "After the face scan, touch the fingerprint sensor. Use the same finger every time, and make sure that finger is already saved in your phone settings."),
        Step(R.drawable.guide_finger,
            "Register once, then log in",
            "First tap Register (face + finger). After that, tap Login any time and repeat the same face and finger."),
        Step(R.drawable.guide_success,
            "Done!",
            "If your face matches and your finger is correct, you are logged in. A different face or a different finger will show an error."),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityHelpBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val inflater = LayoutInflater.from(this)
        for (step in steps) {
            val card = inflater.inflate(R.layout.item_guide, binding.guideContainer, false)
            card.findViewById<ImageView>(R.id.guideImage).setImageResource(step.image)
            card.findViewById<TextView>(R.id.guideTitle).text = step.title
            card.findViewById<TextView>(R.id.guideBody).text = step.body
            binding.guideContainer.addView(card)
        }

        binding.closeButton.setOnClickListener { finish() }
    }
}
