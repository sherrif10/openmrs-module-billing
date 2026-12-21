package org.openmrs.module.billing.web.rest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.openmrs.GlobalProperty;
import org.openmrs.User;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.util.OpenmrsUtil;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MediHealth (2026-12-21): the sound everyone hears when a new bill is made. The system admin can
 * upload their own (MP3, WAV, OGG or M4A, up to 1 MB); with none uploaded, the app plays its
 * built-in chime. The file is kept in the OpenMRS data folder (billing/bill-alert-sound) and its
 * details in the global property billing.billAlert.sound.
 * <p>
 * The upload comes as JSON {"name": file name, "data": the file in base64}: the legacy UI's
 * XSSFilter reads every other request body as text and HTML-escapes it, which spoils a raw sound
 * file; base64 has no characters it changes.
 */
public final class BillAlertSound {
	
	private static final Logger log = LoggerFactory.getLogger(BillAlertSound.class);
	
	static final String GP = "billing.billAlert.sound";
	
	static final int MAX_BYTES = 1024 * 1024;
	
	/** The largest upload body: 1 MB in base64 plus room for the JSON around it. */
	static final int MAX_BODY = MAX_BYTES / 3 * 4 + 8192;
	
	static final String FILE_NAME = "bill-alert-sound";
	
	static final String TOO_BIG = "The sound is too big. Use a short sound of up to 1 MB.";
	
	static final String NOT_SOUND = "This is not a sound file we can play. Use an MP3, WAV, OGG or M4A file.";
	
	static final String CHOOSE = "Choose a sound file first.";
	
	private static final String GET_GLOBAL_PROPERTIES = "Get Global Properties";
	
	private static final ObjectMapper JSON = new ObjectMapper();
	
	private BillAlertSound() {
	}
	
	/** The kind of sound file these bytes start with, or null when it is not a sound we take. */
	static String typeOf(byte[] data) {
		if (data == null || data.length < 12) {
			return null;
		}
		if (starts(data, 0, "ID3") || ((data[0] & 0xFF) == 0xFF && (data[1] & 0xE0) == 0xE0)) {
			return "audio/mpeg";
		}
		if (starts(data, 0, "RIFF") && starts(data, 8, "WAVE")) {
			return "audio/wav";
		}
		if (starts(data, 0, "OggS")) {
			return "audio/ogg";
		}
		if (starts(data, 4, "ftyp")) {
			return "audio/mp4";
		}
		return null;
	}
	
	private static boolean starts(byte[] data, int at, String text) {
		byte[] t = text.getBytes(StandardCharsets.US_ASCII);
		if (data.length < at + t.length) {
			return false;
		}
		for (int i = 0; i < t.length; i++) {
			if (data[at + i] != t[i]) {
				return false;
			}
		}
		return true;
	}
	
	/** Why this upload can't be the sound, or null when it is fine. */
	static String refusal(byte[] data) {
		if (data == null || data.length == 0) {
			return CHOOSE;
		}
		if (data.length > MAX_BYTES) {
			return "The sound is too big: " + (data.length / 1024) + " KB. Use a short sound of up to 1 MB.";
		}
		if (typeOf(data) == null) {
			return NOT_SOUND;
		}
		return null;
	}
	
	/** An upload as it came in: the sound and its file name, or why it is refused. */
	static final class Upload {
		
		final byte[] data;
		
		final String name;
		
		final String refusal;
		
		private Upload(byte[] data, String name, String refusal) {
			this.data = data;
			this.name = name;
			this.refusal = refusal;
		}
	}
	
	/** Reads the upload body: JSON {"name", "data": base64, a data: URL also taken}. */
	static Upload upload(byte[] body) {
		if (body == null || body.length == 0) {
			return new Upload(null, null, CHOOSE);
		}
		if (body.length > MAX_BODY) {
			return new Upload(null, null, TOO_BIG);
		}
		Map<?, ?> json;
		try {
			json = JSON.readValue(body, Map.class);
		}
		catch (IOException | RuntimeException e) {
			return new Upload(null, null,
			        "Send the sound as JSON: {\"name\": the file name, \"data\": the file in base64}.");
		}
		Object name = json == null ? null : json.get("name");
		Object d = json == null ? null : json.get("data");
		String b64 = d instanceof String ? ((String) d).trim() : "";
		if (b64.startsWith("data:") && b64.indexOf(',') > 0) {
			b64 = b64.substring(b64.indexOf(',') + 1);
		}
		if (b64.isEmpty()) {
			return new Upload(null, null, CHOOSE);
		}
		byte[] data;
		try {
			data = Base64.getMimeDecoder().decode(b64);
		}
		catch (IllegalArgumentException e) {
			return new Upload(null, null, NOT_SOUND);
		}
		String refusal = refusal(data);
		return new Upload(refusal == null ? data : null, name instanceof String ? (String) name : null, refusal);
	}
	
	/** A file name that is safe to show back: no folders, at most 80 characters. */
	static String cleanName(String name) {
		// the XSS filter HTML-escapes & < > inside JSON text
		String n = StringUtils.trimToEmpty(name).replace("&amp;", "&").replace("&lt;", "").replace("&gt;", "").replace('\\',
		    '/');
		n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}<>\"]", "");
		n = StringUtils.abbreviate(n, 80);
		return n.isEmpty() ? "sound" : n;
	}
	
	static File folder() {
		return OpenmrsUtil.getDirectoryInApplicationDataDirectory("billing");
	}
	
	static File file() {
		return new File(folder(), FILE_NAME);
	}
	
	/** The uploaded sound's details, or null when the built-in chime is used. */
	@SuppressWarnings("unchecked")
	static Map<String, Object> info() {
		String value;
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			value = Context.getAdministrationService().getGlobalProperty(GP);
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
		if (StringUtils.isBlank(value)) {
			return null;
		}
		try {
			Map<String, Object> m = JSON.readValue(value, LinkedHashMap.class);
			if (m.get("version") == null || !file().isFile()) {
				return null;
			}
			return m;
		}
		catch (IOException e) {
			log.warn("Bad value in " + GP + ": the built-in chime is used", e);
			return null;
		}
	}
	
	/** The uploaded sound's version (changes with each upload), or null for the built-in chime. */
	static String version() {
		Map<String, Object> m = info();
		return m == null ? null : String.valueOf(m.get("version"));
	}
	
	/** Keeps this sound for everyone. The caller has checked who may do it and {@link #refusal}. */
	static Map<String, Object> save(byte[] data, String name, User by) throws IOException {
		File dir = folder();
		File tmp = File.createTempFile(FILE_NAME, ".part", dir);
		try {
			Files.write(tmp.toPath(), data);
			Files.move(tmp.toPath(), file().toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		finally {
			Files.deleteIfExists(tmp.toPath());
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", cleanName(name));
		m.put("type", typeOf(data));
		m.put("size", data.length);
		m.put("uploadedBy",
		    by == null ? null : by.getPersonName() != null ? by.getPersonName().getFullName() : by.getUsername());
		m.put("uploadedAt", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ").format(new Date()));
		m.put("version", sha256(data).substring(0, 16));
		AdministrationService admin = Context.getAdministrationService();
		GlobalProperty gp = admin.getGlobalPropertyObject(GP);
		if (gp == null) {
			gp = new GlobalProperty(GP, null,
			        "MediHealth: the uploaded new-bill sound (details only; the file is in the data folder,"
			                + " billing/bill-alert-sound). Empty: the built-in chime.");
		}
		gp.setPropertyValue(JSON.writeValueAsString(m));
		admin.saveGlobalProperty(gp);
		log.info("New bill sound changed to '" + m.get("name") + "' (" + data.length + " bytes) by "
		        + (by == null ? "?" : by.getUsername()));
		return m;
	}
	
	/** Back to the built-in chime. */
	static void remove(User by) throws IOException {
		AdministrationService admin = Context.getAdministrationService();
		GlobalProperty gp = admin.getGlobalPropertyObject(GP);
		if (gp != null && StringUtils.isNotBlank(gp.getPropertyValue())) {
			gp.setPropertyValue("");
			admin.saveGlobalProperty(gp);
		}
		Files.deleteIfExists(file().toPath());
		log.info("New bill sound set back to the built-in chime by " + (by == null ? "?" : by.getUsername()));
	}
	
	static String sha256(byte[] data) {
		try {
			StringBuilder sb = new StringBuilder();
			for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
