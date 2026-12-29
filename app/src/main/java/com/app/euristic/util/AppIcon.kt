package com.app.euristic.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.app.euristic.R

/**
 * Ganti-ganti icon aplikasi (SVG user 2026-12-29, logo-e-01..08).
 *
 * Launcher entry point adalah activity-alias: satu alias bawaan
 * (icon asli) + delapan alias varian E, semuanya menargetkan
 * MainActivity. Memilih icon = mengaktifkan alias tujuan lalu
 * menonaktifkan alias lain dengan DONT_KILL_APP, jadi proses yang
 * sedang jalan (termasuk playback) tidak dimatikan dan tidak perlu
 * restart paksa. Urutan enable-dulu-baru-disable menjamin tidak
 * pernah ada momen tanpa launcher entry sama sekali.
 *
 * Nama kelas alias absolut memakai namespace manifest
 * (com.app.euristic), bukan applicationId — build debug ber-suffix
 * .debug tetap menunjuk komponen yang sama lewat packageName runtime.
 */
object AppIcon {

    data class Variant(
        val id: String,
        val aliasClass: String,
        /** Drawable preview di Pengaturan (foreground adaptif). */
        val previewRes: Int,
        /** Nomor varian 1..8; 0 = bawaan. */
        val number: Int,
    )

    val DEFAULT = Variant(
        id = "default",
        aliasClass = "com.app.euristic.MainActivityDefault",
        previewRes = R.drawable.euristic_launcher_foreground,
        number = 0,
    )

    val VARIANTS: List<Variant> = listOf(DEFAULT) + listOf(
        R.drawable.ic_launcher_e01_foreground,
        R.drawable.ic_launcher_e02_foreground,
        R.drawable.ic_launcher_e03_foreground,
        R.drawable.ic_launcher_e04_foreground,
        R.drawable.ic_launcher_e05_foreground,
        R.drawable.ic_launcher_e06_foreground,
        R.drawable.ic_launcher_e07_foreground,
        R.drawable.ic_launcher_e08_foreground,
    ).mapIndexed { index, res ->
        val n = index + 1
        Variant(
            id = "e" + n.toString().padStart(2, '0'),
            aliasClass = "com.app.euristic.MainActivityIconE" + n.toString().padStart(2, '0'),
            previewRes = res,
            number = n,
        )
    }

    fun byId(id: String?): Variant =
        VARIANTS.firstOrNull { it.id == id } ?: DEFAULT

    /**
     * Rencana perubahan komponen untuk memilih [targetId]: pasangan
     * (aliasClass, enabled) dengan alias tujuan SELALU pertama dan
     * enabled, sisanya disabled. Murni agar bisa diuji unit.
     */
    fun switchPlan(targetId: String?): List<Pair<String, Boolean>> {
        val target = byId(targetId)
        return listOf(target.aliasClass to true) +
            VARIANTS.filter { it != target }.map { it.aliasClass to false }
    }

    /**
     * Terapkan pilihan ke PackageManager. Mengembalikan id yang
     * benar-benar aktif sesudahnya (dibaca balik), atau null bila
     * gagal — pemanggil tidak boleh menyimpan pilihan yang gagal.
     */
    fun apply(context: Context, targetId: String?): String? {
        val pm = context.packageManager
        return runCatching {
            for ((aliasClass, enabled) in switchPlan(targetId)) {
                pm.setComponentEnabledSetting(
                    ComponentName(context.packageName, aliasClass),
                    if (enabled) {
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    } else {
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    },
                    PackageManager.DONT_KILL_APP,
                )
            }
            currentId(context)
        }.getOrNull()
    }

    /**
     * Id alias yang sedang enabled menurut PackageManager (kebenaran
     * di launcher), null bila tidak ada yang terbaca enabled —
     * misalnya sesaat sesudah install sebelum state tercatat, di
     * mana alias bawaan yang enabled dari manifest.
     */
    fun currentId(context: Context): String? {
        val pm = context.packageManager
        return VARIANTS.firstOrNull { variant ->
            runCatching {
                pm.getComponentEnabledSetting(
                    ComponentName(context.packageName, variant.aliasClass),
                )
            }.getOrNull() == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }?.id
    }
}
