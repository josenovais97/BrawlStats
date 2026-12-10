"""Where the emulator program broke: the module and the calls on the stack, from its crash file. Nothing else is read from it."""
import struct, sys
from minidump.minidumpfile import MinidumpFile

m = MinidumpFile.parse(sys.argv[1])
mods = sorted(((x.baseaddress, x.baseaddress + x.size, x.name) for x in m.modules.modules))


def where(a):
    for lo, hi, name in mods:
        if lo <= a < hi:
            return f"{name.split('/')[-1]}+{a - lo:#x}"


for e in (m.exception.exception_records if m.exception else []):
    r = e.ExceptionRecord
    print('exception', r.ExceptionCode_raw if hasattr(r, 'ExceptionCode_raw') else r.ExceptionCode, 'at', hex(r.ExceptionAddress), where(r.ExceptionAddress), 'thread', e.ThreadId)
    t = next((x for x in m.threads.threads if x.ThreadId == e.ThreadId), None)
    if t:
        try:
            reader = m.get_reader()
            start = t.Stack.StartOfMemoryRange
            data = reader.read(start, min(t.Stack.MemoryLocation.DataSize, 65536))
            seen = 0
            for i in range(0, len(data) - 8, 8):
                w = where(struct.unpack_from('<Q', data, i)[0])
                if w and '.so' in w or w and 'qemu' in w:
                    print('  ', w); seen += 1
                    if seen > 60: break
        except Exception as x:
            print('stack not read', repr(x))
