package space.vvvion.shell.vpn;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class VpnStore {
    private static final String ALIAS = "vvvion-connect-profile-v1";
    private static final int IV_LENGTH = 12;
    private final AtomicFile file;

    VpnStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "connect-profile"));
    }

    JSONObject read() throws Exception {
        synchronized (VpnStore.class) {
            if (!file.getBaseFile().exists()) return new JSONObject();
            byte[] data = file.readFully();
            if (data.length < 1 + IV_LENGTH + 16 || data[0] != 1) {
                throw new GeneralSecurityException("Invalid profile file");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, data, 1, IV_LENGTH));
            byte[] clear = cipher.doFinal(data, 1 + IV_LENGTH, data.length - 1 - IV_LENGTH);
            try {
                return new JSONObject(new String(clear, StandardCharsets.UTF_8));
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        }
    }

    void write(JSONObject profile) throws Exception {
        synchronized (VpnStore.class) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] clear = profile.toString().getBytes(StandardCharsets.UTF_8);
            byte[] encrypted;
            try {
                encrypted = cipher.doFinal(clear);
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
            FileOutputStream output = file.startWrite();
            try {
                output.write(1);
                output.write(cipher.getIV());
                output.write(encrypted);
                file.finishWrite(output);
            } catch (Exception e) {
                file.failWrite(output);
                throw e;
            }
        }
    }

    interface Edit { void apply(JSONObject profile) throws Exception; }

    void edit(Edit edit) throws Exception {
        synchronized (VpnStore.class) {
            JSONObject profile = read();
            edit.apply(profile);
            write(profile);
        }
    }

    void clear() {
        synchronized (VpnStore.class) {
            file.delete();
        }
    }

    boolean hasProfile() {
        return file.getBaseFile().isFile();
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(ALIAS, null) instanceof SecretKey secret) return secret;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
}
