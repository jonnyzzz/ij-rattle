// Counts visits with PostHog: page views and new gift cards, without cookies or anything else stored in the browser. What is sent has to match privacy.html
import posthog from './posthog-1.467.8.js'

// Takes off what is behind the # in every address of this website. On gift.html it holds the names on a card
function withoutFragments(value) {
  if (typeof value === 'string') return /^https?:/.test(value) ? value.split('#')[0] : value
  if (Array.isArray(value)) return value.map(withoutFragments)
  if (value?.constructor === Object) return Object.fromEntries(Object.entries(value).map(([key, inner]) => [key, withoutFragments(inner)]))
  return value
}

const asksNotTo = navigator.globalPrivacyControl || navigator.doNotTrack === '1'
if (location.hostname === 'ratchet-ide.dev' && !asksNotTo) {
  posthog.init('phc_IPtbjwwy9YIGg0YNHNxYBePijvTvHEcKAjohah6obYW', {
    api_host: 'https://us.i.posthog.com',
    cookieless_mode: 'always',
    person_profiles: 'never',
    capture_pageview: true,
    before_send: withoutFragments,
    // Hides the click IDs that ads add to addresses
    mask_personal_data_properties: true,
    // All else is off here, whatever the settings of the PostHog project say
    capture_pageleave: false,
    autocapture: false,
    rageclick: false,
    capture_dead_clicks: false,
    capture_heatmaps: false,
    capture_performance: false,
    capture_exceptions: false,
    disable_session_recording: true,
    disable_surveys: true,
    disable_web_experiments: true,
    disable_external_dependency_loading: true,
    advanced_disable_flags: true,
    property_denylist: ['$screen_height', '$screen_width', '$viewport_height', '$viewport_width', '$browser_language', '$browser_language_prefix', '$device_id'],
  })
  // From gift.js
  document.addEventListener('gift-card-created', ({ detail: { theorem, how } }) => posthog.capture('gift_card_created', { theorem, how }))
}
