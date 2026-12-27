package com.dsaeveryday.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockableTest {
    @Test fun `banks, payments, codes and health stay open`() {
        listOf(
            "com.sbi.lotusintouch" to "YONO SBI: Banking", "com.snapwork.hdfc" to "HDFC Bank", "com.csam.icici" to "iMobile Pay",
            "com.google.android.apps.nbu.paisa.user" to "Google Pay", "com.samsung.android.spay" to "Samsung Wallet",
            "com.azure.authenticator" to "Authenticator", "com.sec.android.app.shealth" to "Samsung Health", "in.gov.sos" to "112 SOS", "com.google.android.apps.safetyhub" to "Personal Safety",
        ).forEach { (pkg, name) -> assertTrue(name, Lockable.soundsEssential(pkg, name)) }
    }

    @Test fun `distractions can be locked`() {
        listOf(
            "com.netflix.mediaclient" to "Netflix", "com.spotify.music" to "Spotify", "com.android.chrome" to "Chrome",
            "com.amazon.mShop.android.shopping" to "Amazon Shopping", "in.startv.hotstar" to "JioHotstar", "com.android.vending" to "Google Play Games",
            "com.flipkart.android" to "Flipkart", "com.application.zomato" to "Zomato", "in.cricbuzz" to "Cricbuzz",
        ).forEach { (pkg, name) -> assertFalse(name, Lockable.soundsEssential(pkg, name)) }
    }
}
