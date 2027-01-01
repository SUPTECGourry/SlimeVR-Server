package dev.slimevr.desktop.platform

import dev.slimevr.desktop.platform.ProtobufMessages.ProtobufMessage
import dev.slimevr.desktop.platform.ProtobufMessages.TrackerAdded
import dev.slimevr.tracking.trackers.Tracker
import dev.slimevr.tracking.trackers.TrackerPosition
import dev.slimevr.tracking.trackers.TrackerRole
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class HideSharedTrackersTests {
	private class TestBridge : ProtobufBridge("test") {
		var hidden = false
		private val sent = mutableListOf<String>()

		override fun shouldHideSharedTrackers() = hidden
		override fun signalSend() {}
		override fun sendMessageReal(message: ProtobufMessage?): Boolean {
			sent += when {
				message!!.hasTrackerAdded() -> "added ${message.trackerAdded.trackerId}"
				message.hasTrackerStatus() -> "${message.trackerStatus.status} ${message.trackerStatus.trackerId}"
				message.hasPosition() -> "position ${message.position.trackerId}"
				else -> "other"
			}
			return true
		}

		fun connect() = reconnected()

		/** Runs a server tick, in which the driver sent something */
		fun tick() {
			messageReceived(ProtobufMessage.getDefaultInstance())
			dataRead()
			dataWrite()
		}

		fun takeSent(): List<String> {
			updateMessageQueue()
			return sent.toList().also { sent.clear() }
		}

		override fun createNewTracker(trackerAdded: TrackerAdded): Tracker = error("Not used")
		override fun getShareSetting(role: TrackerRole) = false
		override fun changeShareSettings(role: TrackerRole?, share: Boolean) {}
		override fun updateShareSettingsAutomatically() = false
		override fun getAutomaticSharedTrackers() = false
		override fun setAutomaticSharedTrackers(value: Boolean) {}
		override fun getBridgeConfigKey() = "test"
		override fun startBridge() {}
		override fun stopBridge() {}
		override fun isConnected() = true
	}

	private val bridge = TestBridge()
	private fun mkTracker(id: Int, position: TrackerPosition) = Tracker(
		null,
		id,
		"tracker$id",
		trackerPosition = position,
		hasPosition = true,
		hasRotation = true,
		isInternal = true,
		isComputed = true,
	)
	private val waist = mkTracker(1, TrackerPosition.HIP)
	private val chest = mkTracker(2, TrackerPosition.UPPER_CHEST)

	@Test
	fun hidingDisconnectsAndShowingBringsBack() {
		bridge.addSharedTracker(waist)
		bridge.tick()
		assertEquals(listOf("added 1", "position 1"), bridge.takeSent())

		bridge.hidden = true
		bridge.tick()
		bridge.tick()
		// Nothing may follow, as any position makes SteamVR show the tracker again
		assertEquals(listOf("DISCONNECTED 1"), bridge.takeSent())

		bridge.hidden = false
		bridge.tick()
		assertEquals(listOf("added 1", "position 1"), bridge.takeSent())
	}

	@Test
	fun changesWhileHiddenApplyOnceShown() {
		bridge.hidden = true
		bridge.addSharedTracker(waist)
		bridge.addSharedTracker(chest)
		bridge.removeSharedTracker(waist)
		bridge.connect()
		bridge.tick()
		assertEquals(listOf("DISCONNECTED 1"), bridge.takeSent())

		bridge.hidden = false
		bridge.tick()
		assertEquals(listOf("added 2", "position 2"), bridge.takeSent())
	}

	@Test
	fun hidingBeforeSteamVRStartsNeverAddsTrackers() {
		bridge.addSharedTracker(waist)
		bridge.addSharedTracker(chest)
		bridge.removeSharedTracker(chest)
		bridge.hidden = true
		bridge.tick()

		// SteamVR connects only now, and gets what was queued before
		bridge.connect()
		assertEquals(listOf("DISCONNECTED 2", "DISCONNECTED 1"), bridge.takeSent())
	}
}
