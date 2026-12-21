/*
 * Minimal ZIP writer used by the "Download all" action when several Java files
 * have been converted at once. Entries are stored (no compression), which keeps
 * the implementation dependency-free and is plenty for source code.
 *
 * Exposes window.JmZip.makeZip(entries) where entries is an array of
 * { name: string, text: string } and the result is a Uint8Array.
 */
(function () {
    'use strict';

    const CRC_TABLE = (function () {
        const table = new Uint32Array(256);
        for (let n = 0; n < 256; n++) {
            let c = n;
            for (let k = 0; k < 8; k++) {
                c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
            }
            table[n] = c >>> 0;
        }
        return table;
    })();

    function crc32(bytes) {
        let crc = 0xFFFFFFFF;
        for (let i = 0; i < bytes.length; i++) {
            crc = CRC_TABLE[(crc ^ bytes[i]) & 0xFF] ^ (crc >>> 8);
        }
        return (crc ^ 0xFFFFFFFF) >>> 0;
    }

    function makeZip(entries) {
        const encoder = new TextEncoder();
        const chunks = [];
        const central = [];
        let offset = 0;
        let count = 0;

        entries.forEach(function (entry) {
            const data = encoder.encode(entry.text || '');
            const name = encoder.encode(entry.name);
            const crc = crc32(data);

            const local = new Uint8Array(30 + name.length);
            const lv = new DataView(local.buffer);
            lv.setUint32(0, 0x04034b50, true);   // local file header signature
            lv.setUint16(4, 20, true);           // version needed
            lv.setUint16(6, 0x0800, true);       // UTF-8 file names
            lv.setUint16(8, 0, true);            // stored
            lv.setUint32(14, crc, true);
            lv.setUint32(18, data.length, true);
            lv.setUint32(22, data.length, true);
            lv.setUint16(26, name.length, true);
            local.set(name, 30);
            chunks.push(local, data);

            const header = new Uint8Array(46 + name.length);
            const cv = new DataView(header.buffer);
            cv.setUint32(0, 0x02014b50, true);   // central directory signature
            cv.setUint16(4, 20, true);           // version made by
            cv.setUint16(6, 20, true);           // version needed
            cv.setUint16(8, 0x0800, true);       // UTF-8 file names
            cv.setUint16(10, 0, true);           // stored
            cv.setUint32(16, crc, true);
            cv.setUint32(20, data.length, true);
            cv.setUint32(24, data.length, true);
            cv.setUint16(28, name.length, true);
            cv.setUint32(42, offset, true);      // offset of the local header
            header.set(name, 46);
            central.push(header);

            offset += local.length + data.length;
            count++;
        });

        const centralSize = central.reduce(function (total, chunk) { return total + chunk.length; }, 0);
        const end = new Uint8Array(22);
        const ev = new DataView(end.buffer);
        ev.setUint32(0, 0x06054b50, true);       // end of central directory
        ev.setUint16(8, count, true);
        ev.setUint16(10, count, true);
        ev.setUint32(12, centralSize, true);
        ev.setUint32(16, offset, true);

        const all = chunks.concat(central, [end]);
        const total = all.reduce(function (size, chunk) { return size + chunk.length; }, 0);
        const out = new Uint8Array(total);
        let position = 0;
        all.forEach(function (chunk) {
            out.set(chunk, position);
            position += chunk.length;
        });
        return out;
    }

    window.JmZip = { makeZip: makeZip, crc32: crc32 };
})();
