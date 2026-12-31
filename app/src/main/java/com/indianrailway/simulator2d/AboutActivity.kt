package com.indianrailway.simulator2d

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.indianrailway.simulator2d.databinding.ActivityAboutBinding

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvAboutDescription.text = getString(
            R.string.about_message, GameSaveManager(this).getTotalDistanceKm()
        )
        binding.btnAboutBack.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }
        binding.btnJayGithub.setOnClickListener { openGitHub(R.string.jay_github_url) }
        binding.btnHarshGithub.setOnClickListener { openGitHub(R.string.harsh_github_url) }
        UiEffects.applyPressAnimation(
            binding.btnAboutBack, binding.btnJayGithub, binding.btnHarshGithub
        )
    }

    private fun openGitHub(urlRes: Int) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(urlRes))))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.github_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}

// Developer credits, app version metadata, and simulator overview notes
