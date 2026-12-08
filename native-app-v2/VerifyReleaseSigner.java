import com.android.apksig.ApkVerifier;

import java.io.File;
import java.security.MessageDigest;
import java.util.HexFormat;

final class VerifyReleaseSigner {
    public static void main(String[] args) throws Exception {
        var result = new ApkVerifier.Builder(new File(args[0])).build().verify();
        if (!result.isVerified() || (!result.isVerifiedUsingV2Scheme() && !result.isVerifiedUsingV3Scheme())) {
            throw new IllegalStateException("APK signature verification failed: " + result.getAllErrors());
        }
        var certificates = result.getSignerCertificates();
        if (certificates.size() != 1) {
            throw new IllegalStateException("Expected exactly one release signer");
        }
        var fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(certificates.get(0).getEncoded()));
        System.out.println("Release APK signer SHA-256: " + fingerprint);
        if (!fingerprint.equalsIgnoreCase(args[1])) {
            throw new IllegalStateException("APK signer differs from the existing Android release signer");
        }
    }
}
