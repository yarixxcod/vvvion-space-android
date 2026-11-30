#!/usr/bin/env python3
"""Backport of sing-box 1.15 `tls.certificate_sha256` (client side) onto the pinned 1.14.5 source.

Hysteria2 links pin a server with `pinSHA256`: the SHA-256 of the whole DER certificate, the
same value sing-box 1.15 accepts as `certificate_sha256`. 1.14 only has
`certificate_public_key_sha256` (a hash of the public key), which is a different value.
Semantics follow 1.15 exactly (common/tls/std_client.go, VerifyPinnedCertificate): a pinned
leaf certificate replaces CA verification, and a certificate that does not match is refused.
Usage: sing-box-certificate-sha256.py <sing-box source directory>
"""
import sys
from pathlib import Path

root = Path(sys.argv[1])


def edit(name, old, new, count=1):
    path = root / name
    text = path.read_text()
    if text.count(old) != count:
        raise SystemExit(f"Unexpected sing-box source: {name}")
    path.write_text(text.replace(old, new))


edit("option/tls.go",
     '\tCertificatePublicKeySHA256 badoption.Listable[[]byte]          `json:"certificate_public_key_sha256,omitempty"`\n',
     '\tCertificateSHA256          badoption.Listable[[]byte]          `json:"certificate_sha256,omitempty"`\n'
     '\tCertificatePublicKeySHA256 badoption.Listable[[]byte]          `json:"certificate_public_key_sha256,omitempty"`\n')
for client in ("common/tls/std_client.go", "common/tls/utls_client.go"):
    edit(client,
         '\tif len(options.CertificatePublicKeySHA256) > 0 {\n'
         '\t\tif len(options.Certificate) > 0 || options.CertificatePath != "" {\n'
         '\t\t\treturn nil, E.New("certificate_public_key_sha256 is conflict with certificate or certificate_path")\n'
         '\t\t}\n'
         '\t\ttlsConfig.InsecureSkipVerify = true\n'
         '\t\ttlsConfig.VerifyPeerCertificate = func(rawCerts [][]byte, verifiedChains [][]*x509.Certificate) error {\n'
         '\t\t\treturn VerifyPublicKeySHA256(options.CertificatePublicKeySHA256, rawCerts)\n',
         '\tif len(options.CertificateSHA256) > 0 || len(options.CertificatePublicKeySHA256) > 0 {\n'
         '\t\tif len(options.Certificate) > 0 || options.CertificatePath != "" {\n'
         '\t\t\treturn nil, E.New("certificate_sha256 or certificate_public_key_sha256 is conflict with certificate or certificate_path")\n'
         '\t\t}\n'
         '\t\ttlsConfig.InsecureSkipVerify = true\n'
         '\t\ttlsConfig.VerifyPeerCertificate = func(rawCerts [][]byte, verifiedChains [][]*x509.Certificate) error {\n'
         '\t\t\treturn VerifyPinnedCertificate(options.CertificateSHA256, options.CertificatePublicKeySHA256, rawCerts)\n')
edit("common/tls/std_client.go",
     'func VerifyPublicKeySHA256(knownHashValues [][]byte, rawCerts [][]byte) error {\n',
     '// VerifyPinnedCertificate accepts the peer when its leaf certificate or its public key matches a pin.\n'
     'func VerifyPinnedCertificate(certificateHashes [][]byte, publicKeyHashes [][]byte, rawCerts [][]byte) error {\n'
     '\tif len(rawCerts) == 0 {\n'
     '\t\treturn E.New("missing peer certificate")\n'
     '\t}\n'
     '\tcertificateHash := sha256.Sum256(rawCerts[0])\n'
     '\tfor _, value := range certificateHashes {\n'
     '\t\tif bytes.Equal(value, certificateHash[:]) {\n'
     '\t\t\treturn nil\n'
     '\t\t}\n'
     '\t}\n'
     '\tif len(publicKeyHashes) > 0 {\n'
     '\t\treturn VerifyPublicKeySHA256(publicKeyHashes, rawCerts)\n'
     '\t}\n'
     '\treturn E.New("unrecognized peer certificate: sha256 ", base64.StdEncoding.EncodeToString(certificateHash[:]))\n'
     '}\n\n'
     'func VerifyPublicKeySHA256(knownHashValues [][]byte, rawCerts [][]byte) error {\n')
