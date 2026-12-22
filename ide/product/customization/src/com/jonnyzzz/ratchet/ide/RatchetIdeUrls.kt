package com.jonnyzzz.ratchet.ide

import com.intellij.platform.ide.customization.ExternalProductResourceUrls
import com.intellij.util.Url
import com.intellij.util.Urls

/**
 * Where the Help menu leads. There is no update server, so [updateMetadataUrl] stays empty and the IDE doesn't ask JetBrains'
 * server for updates of itself.
 */
internal class RatchetIdeUrls : ExternalProductResourceUrls {
  override val downloadPageUrl: Url
    get() = Urls.newFromEncoded("https://ratchet-ide.dev/")

  override val gettingStartedPageUrl: Url
    get() = Urls.newFromEncoded("https://ratchet-ide.dev/")

  override val bugReportUrl: (String) -> Url
    get() = { description -> Urls.newFromEncoded("https://github.com/jonnyzzz/ij-rattle/issues/new").addParameters(mapOf("body" to description)) }
}
