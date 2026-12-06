"""Validate the consecutive MPEG-1 Layer III frames in the native smoke-test output."""
import pathlib
import sys
data = pathlib.Path(sys.argv[1]).read_bytes()
offset = frames = 0
rates = (44100, 48000, 32000)
bitrates = (0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
while offset + 4 <= len(data):
    h = int.from_bytes(data[offset:offset+4], "big")
    assert h & 0xFFE00000 == 0xFFE00000, ("Bad sync", offset)
    assert (h >> 19) & 3 == 3 and (h >> 17) & 3 == 1, ("Not MPEG-1 Layer III", offset)
    rate_index = (h >> 10) & 3
    assert rate_index < len(rates)
    rate = rates[rate_index]
    bitrate = bitrates[(h >> 12) & 15]
    assert rate == 44100 and bitrate == 96
    frame_len = 144000 * bitrate // rate + ((h >> 9) & 1)
    assert frame_len > 4 and offset + frame_len <= len(data)
    offset += frame_len
    frames += 1
assert offset == len(data) and frames >= 40, (offset, len(data), frames)
print(f"Verified {frames} consecutive MPEG-1 Layer III frames ({len(data)} bytes)")
