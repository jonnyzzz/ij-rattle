package com.jonnyzzz.ratchet.ide

import java.time.Duration
import java.time.Instant

/** What the user has said about the use of these builds. The terms decide who needs a subscription. */
internal enum class Use { UNDECIDED, PERSONAL, WORK }

/**
 * Whether these builds may be used for work now. The IDE only reminds. It never stops working and never hides a feature: people's code
 * must stay within reach.
 */
internal sealed interface SupportStatus {
  data object Undecided : SupportStatus
  data object Personal : SupportStatus
  data class Trial(val daysLeft: Long) : SupportStatus
  data object TrialOver : SupportStatus
  data class Subscribed(val until: Instant) : SupportStatus
  data class SubscriptionOver(val since: Instant) : SupportStatus

  companion object {
    val TRIAL: Duration = Duration.ofDays(30)

    fun of(use: Use, trialStart: Instant?, key: LicenseKey?, now: Instant): SupportStatus = when {
      key != null && now < key.expires -> Subscribed(key.expires)
      use == Use.UNDECIDED -> Undecided
      use == Use.PERSONAL -> Personal
      key != null -> SubscriptionOver(key.expires)
      trialStart == null -> TrialOver
      else -> {
        val left = Duration.between(now, trialStart + TRIAL)
        if (left > Duration.ZERO) Trial((left.toSeconds() + 86_399) / 86_400) else TrialOver
      }
    }
  }
}
