package org.openmrs.module.billing.web.rest.controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.junit.Test;

/**
 * 2026-12-21: the system admin's own new-bill sound: which files are taken, and the upload limit.
 */
public class BillAlertSoundTest {
	
	private static byte[] head(String start, int size) {
		byte[] b = new byte[size];
		byte[] s = start.getBytes(StandardCharsets.ISO_8859_1);
		System.arraycopy(s, 0, b, 0, s.length);
		return b;
	}
	
	@Test
	public void knowsTheSoundFilesItTakes() {
		assertEquals("audio/mpeg", BillAlertSound.typeOf(head("ID3", 64)));
		byte[] mp3NoTag = new byte[64];
		mp3NoTag[0] = (byte) 0xFF;
		mp3NoTag[1] = (byte) 0xFB;
		assertEquals("audio/mpeg", BillAlertSound.typeOf(mp3NoTag));
		assertEquals("audio/wav", BillAlertSound.typeOf(head("RIFF\0\0\0\0WAVEfmt ", 64)));
		assertEquals("audio/ogg", BillAlertSound.typeOf(head("OggS", 64)));
		assertEquals("audio/mp4", BillAlertSound.typeOf(head("\0\0\0\u0020ftypM4A ", 64)));
	}
	
	@Test
	public void refusesWhatIsNotASound() {
		assertNull(BillAlertSound.typeOf(head("<html><script>", 64)));
		assertNull(BillAlertSound.typeOf(head("%PDF-1.7", 64)));
		assertNull(BillAlertSound.typeOf(head("RIFF\0\0\0\0AVI LIST", 64)));
		assertNull(BillAlertSound.typeOf(new byte[3]));
		assertTrue(BillAlertSound.refusal(head("<svg onload=x>", 64)).contains("not a sound file"));
		assertTrue(BillAlertSound.refusal(new byte[0]).contains("Choose a sound file"));
		assertTrue(BillAlertSound.refusal(null).contains("Choose a sound file"));
	}
	
	@Test
	public void takesUpTo1MbOnly() {
		byte[] ok = head("ID3", BillAlertSound.MAX_BYTES);
		assertNull(BillAlertSound.refusal(ok));
		byte[] big = head("ID3", BillAlertSound.MAX_BYTES + 1);
		assertTrue(BillAlertSound.refusal(big).contains("too big"));
	}
	
	@Test
	public void readsNoMoreThanTheLimit() throws Exception {
		byte[] body = new byte[50000];
		Arrays.fill(body, (byte) 7);
		assertEquals(20001, BillAlertsRestController.readAtMost(new ByteArrayInputStream(body), 20001).length);
		assertEquals(50000, BillAlertsRestController.readAtMost(new ByteArrayInputStream(body), 60000).length);
	}
	
	private static byte[] json(String name, String data) {
		return ("{\"name\":\"" + name + "\",\"data\":\"" + data + "\"}").getBytes(StandardCharsets.UTF_8);
	}
	
	@Test
	public void takesTheSoundAsJsonWithBase64() {
		byte[] wav = head("RIFF\u0088g\0\0WAVEfmt ", 2000);
		wav[1500] = (byte) 0xC3; // bytes that are not text: the XSS filter would spoil them in a raw body
		String b64 = Base64.getEncoder().encodeToString(wav);
		BillAlertSound.Upload up = BillAlertSound.upload(json("till-bell.wav", b64));
		assertNull(up.refusal);
		assertArrayEquals(wav, up.data);
		assertEquals("till-bell.wav", up.name);
		
		BillAlertSound.Upload dataUrl = BillAlertSound.upload(json("a.wav", "data:audio/wav;base64," + b64));
		assertNull(dataUrl.refusal);
		assertArrayEquals(wav, dataUrl.data);
		
		// what the XSS filter does to the JSON text (& < > escaped) leaves base64 as it is
		String filtered = new String(json("a&b.wav", b64), StandardCharsets.UTF_8).replace("&", "&amp;");
		BillAlertSound.Upload f = BillAlertSound.upload(filtered.getBytes(StandardCharsets.UTF_8));
		assertArrayEquals(wav, f.data);
		assertEquals("a&b.wav", BillAlertSound.cleanName(f.name));
	}
	
	@Test
	public void refusesBadUploads() {
		assertEquals(BillAlertSound.CHOOSE, BillAlertSound.upload(new byte[0]).refusal);
		assertEquals(BillAlertSound.CHOOSE, BillAlertSound.upload(json("a.wav", "")).refusal);
		assertTrue(BillAlertSound.upload(head("RIFF\0\0\0\0WAVE", 64)).refusal.startsWith("Send the sound as JSON"));
		assertEquals(BillAlertSound.NOT_SOUND, BillAlertSound.upload(json("a.wav", "not*base64!")).refusal);
		String html = Base64.getEncoder()
		        .encodeToString("<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
		BillAlertSound.Upload h = BillAlertSound.upload(json("a.mp3", html));
		assertEquals(BillAlertSound.NOT_SOUND, h.refusal);
		assertNull(h.data);
		byte[] big = head("ID3", BillAlertSound.MAX_BYTES + 5000);
		assertTrue(BillAlertSound.upload(json("big.mp3", Base64.getEncoder().encodeToString(big))).refusal
		        .startsWith("The sound is too big"));
		assertEquals(BillAlertSound.TOO_BIG, BillAlertSound.upload(new byte[BillAlertSound.MAX_BODY + 1]).refusal);
	}
	
	@Test
	public void keepsOnlyAPlainFileName() {
		assertEquals("bell.mp3", BillAlertSound.cleanName("C:\\Users\\nurse\\bell.mp3"));
		assertEquals("bell.mp3", BillAlertSound.cleanName("../../etc/bell.mp3"));
		assertEquals("bellscript.mp3", BillAlertSound.cleanName("bell<script>.mp3"));
		assertEquals("ab.mp3", BillAlertSound.cleanName("a<\"b>.mp3"));
		assertEquals("sound", BillAlertSound.cleanName("  "));
		assertEquals("sound", BillAlertSound.cleanName(null));
		assertTrue(BillAlertSound.cleanName(new String(new char[200]).replace('\0', 'x')).length() <= 80);
	}
}
