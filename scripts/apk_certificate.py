"""Print SHA-256 of the first v2 signer certificate, or fail closed.

This compares Android upgrade identity; it is not an APK signature verifier.
The APK itself is built by Gradle's signing task.
"""
import hashlib
import struct
import sys
from pathlib import Path

def u32(data, offset=0):
    return struct.unpack_from("<I", data, offset)[0]

def u64(data, offset=0):
    return struct.unpack_from("<Q", data, offset)[0]

def length_prefixed(data, offset):
    length = u32(data, offset)
    end = offset + 4 + length
    if end > len(data):
        raise ValueError("Invalid signing block field")
    return data[offset + 4:end], end

def fingerprint(path):
    data = Path(path).read_bytes()
    end = data.rfind(b"PK\x05\x06")
    if end < 0:
        raise ValueError("Invalid APK ZIP")
    central = u32(data, end + 16)
    if data[central - 16:central] != b"APK Sig Block 42":
        raise ValueError("No APK signing block")
    start = central - 8 - u64(data, central - 24)
    pairs = data[start + 8:central - 24]
    cursor = 0
    while cursor < len(pairs):
        count = u64(pairs, cursor)
        pair = pairs[cursor + 8:cursor + 8 + count]
        if count < 4 or len(pair) != count:
            raise ValueError("Invalid APK signing pair")
        cursor += 8 + count
        if u32(pair) == 0x7109871a:
            signers, _ = length_prefixed(pair, 4)
            signer, _ = length_prefixed(signers, 0)
            signed, _ = length_prefixed(signer, 0)
            _, pos = length_prefixed(signed, 0)
            certificates, _ = length_prefixed(signed, pos)
            cert, _ = length_prefixed(certificates, 0)
            return hashlib.sha256(cert).hexdigest()
    raise ValueError("No v2 signer certificate")

if __name__ == "__main__":
    print(fingerprint(sys.argv[1]))
