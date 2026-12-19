package com.xlythe.sms

import android.os.Build
import androidx.annotation.RequiresApi
import com.xlythe.saolauncher.menu.embed.PlayerProfileProvider

/**
 * Shares the phone's own number with SAO Launcher's player card. As the default SMS app Fetch may
 * read it, so the launcher needn't ask for the phone permission itself.
 */
@RequiresApi(Build.VERSION_CODES.R)
class PlayerNumberProvider : PlayerProfileProvider() {
    override val trustedHosts: Set<String> = setOf(SAO_LAUNCHER_CERTIFICATE)
}
