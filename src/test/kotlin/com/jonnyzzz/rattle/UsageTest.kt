package com.jonnyzzz.rattle

import com.google.gson.JsonParser
import com.intellij.ide.DataManager
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.configurationStore.deserializeState
import com.intellij.configurationStore.serialize
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.usage.Answer
import com.jonnyzzz.rattle.usage.SourceFilesInUse
import com.jonnyzzz.rattle.usage.Usage
import com.jonnyzzz.rattle.usage.answer
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

class UsageTest : BasePlatformTestCase() {
  private val deliver = Usage.deliver

  override fun tearDown() {
    try { answer.value = null; answer.asked = false; Usage.deliver = deliver } finally { super.tearDown() }
  }

  fun testSendsNothingWithoutAYes() {
    assertNull(answer.id)
    assertFalse(Usage.takeTurn(1_000_000))
    answer.value = false
    assertNull(answer.id)
    assertFalse(Usage.takeTurn(1_000_000))
  }

  fun testReportsEvery12Hours() {
    answer.value = true
    assertTrue(Usage.takeTurn(1_000_000))
    assertFalse(Usage.takeTurn(1_000_000))
    assertFalse(Usage.takeTurn(1_000_000 + Usage.PERIOD_SECONDS - 1))
    assertTrue(Usage.takeTurn(1_000_000 + Usage.PERIOD_SECONDS))
  }

  fun testOnlyUseOfASourceFileCounts() {
    var reports = 0
    Usage.deliver = { id, _ -> assertEquals(answer.id, id); reports++ }
    fun type() = SourceFilesInUse().beforeEditorTyping('a', DataManager.getInstance().getDataContext(myFixture.editor.contentComponent))

    myFixture.configureByText("a.rt", "fn main() {}")
    type()
    assertEquals(0, reports)
    assertNull("Only asked", answer.value)
    answer.value = false
    type()
    assertEquals(0, reports)
    answer.value = true
    myFixture.configureByText("a.txt", "text")
    type()
    assertEquals(0, reports)
    myFixture.configureByText("a.antt", "-- text")
    assertEquals("Opening a file is no use", 0, reports)
    type()
    type()
    assertEquals(1, reports)
  }

  fun testANoForgetsTheId() {
    answer.value = true
    val first = answer.id
    assertNotNull(first)
    answer.value = true
    assertEquals(first, answer.id)
    answer.value = false
    assertNull(answer.id)
    answer.value = true
    assertFalse(first == answer.id)
  }

  fun testKeepsItsStateInAFile() {
    answer.value = true
    answer.asked = true
    answer.sentAt = 1_000_000
    val file = serialize(answer.state)!!
    val restored = Answer().apply { loadState(deserializeState(file, Answer.Data::class.java)!!) }
    assertEquals(listOf<Any?>(true, answer.id, true, 1_000_000L), listOf(restored.value, restored.id, restored.asked, restored.sentAt))
    answer.value = false
    assertFalse("The ID is gone from the file too", com.intellij.openapi.util.JDOMUtil.write(serialize(answer.state)!!).contains(restored.id!!))
  }

  fun testAYesWithoutAnIdGetsOne() {
    answer.loadState(Answer.Data().apply { consent = Answer.Consent.YES })
    val reported = mutableListOf<String>()
    Usage.deliver = { id, _ -> reported += id }
    myFixture.configureByText("a.rt", "fn main() {}")
    SourceFilesInUse().beforeEditorTyping('a', DataManager.getInstance().getDataContext(myFixture.editor.contentComponent))
    assertEquals(listOf(answer.id), reported)
    assertEquals("The same one from now on", answer.id, answer.state.id)
  }

  fun testEnvironmentForbids() {
    for (value in listOf("0", "false", " OFF ", "no")) assertTrue(value, Usage.forbidden(mapOf("RATCHET_IDE_ANALYTICS" to value)))
    for (value in listOf("1", "true")) assertTrue(value, Usage.forbidden(mapOf("DO_NOT_TRACK" to value)))
    for (allowed in listOf(emptyMap(), mapOf("RATCHET_IDE_ANALYTICS" to "1"), mapOf("DO_NOT_TRACK" to "0"), mapOf("DO_NOT_TRACK" to ""))) {
      assertFalse(allowed.toString(), Usage.forbidden(allowed))
    }
  }

  /** The names of everything that is sent. The privacy policy lists the same: change both together. */
  fun testRequest() {
    val now = Instant.parse("2026-12-22T10:00:00.123Z")
    val id = UUID.randomUUID().toString()
    var headers = emptyMap<String, String>()
    var body = ""
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") {
      headers = it.requestHeaders.entries.associate { (name, values) -> name.lowercase() to values.single() }
      body = it.requestBody.readBytes().decodeToString()
      it.sendResponseHeaders(200, 2)
      it.responseBody.use { out -> out.write("{}".toByteArray()) }
    }
    server.start()
    try {
      ApplicationManager.getApplication().executeOnPooledThread {
        Usage.send("http://127.0.0.1:${server.address.port}/", Usage.body(id, now), now)
      }.get(20, TimeUnit.SECONDS)
    }
    finally { server.stop(0) }

    assertTrue(headers.getValue("authorization").startsWith("Bearer phc_"))
    assertEquals("application/json", headers["content-type"])
    assertEquals("1", headers["posthog-attempt"])
    assertEquals("2026-12-22T10:00:00.123Z", headers["posthog-request-timestamp"])
    assertTrue(headers.getValue("posthog-sdk-info").matches(Regex("ij-rattle/\\S+")))
    UUID.fromString(headers.getValue("posthog-request-id"))

    val event = JsonParser.parseString(body).asJsonObject.getAsJsonArray("batch").single().asJsonObject
    assertEquals(setOf("event", "uuid", "distinct_id", "timestamp", "options", "properties"), event.keySet())
    assertEquals("plugin used", event["event"].asString)
    assertEquals(id, event["distinct_id"].asString)
    assertEquals(7, UUID.fromString(event["uuid"].asString).version())
    assertEquals(2, UUID.fromString(event["uuid"].asString).variant())
    assertFalse(event.getAsJsonObject("options")["process_person_profile"].asBoolean)
    val properties = event.getAsJsonObject("properties")
    assertEquals(setOf("plugin_version", "ide", "ide_product", "ide_version", "ide_build", "system", "processor", "\$geoip_disable"), properties.keySet())
    assertEquals(ApplicationInfo.getInstance().fullVersion, properties["ide_version"].asString)
    // Like IU-262.10968.63
    assertTrue(properties["ide_build"].asString, properties["ide_build"].asString.matches(Regex("[A-Z]+-\\d+(\\.\\d+)+")))
  }
}
