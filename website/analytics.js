// Counts visits with PostHog: page views only, without cookies or anything else stored in the browser. What is sent has to match privacy.html
import posthog from './posthog-1.467.8.js'

const asksNotTo = navigator.globalPrivacyControl || navigator.doNotTrack === '1'
if (location.hostname === 'ratchet-ide.dev' && !asksNotTo) {
  posthog.init('phc_IPtbjwwy9YIGg0YNHNxYBePijvTvHEcKAjohah6obYW', {
    api_host: 'https://us.i.posthog.com',
    cookieless_mode: 'always',
    person_profiles: 'never',
    capture_pageview: true,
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
}
