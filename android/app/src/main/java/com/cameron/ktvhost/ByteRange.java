package com.cameron.ktvhost;

/** HTTP "Range: bytes=a-b" parsing for the saved-video server. */
final class ByteRange {
    /** {first, last} inclusive; whole file if header absent; null if unsatisfiable. */
    static long[] parse(String header, long size) {
        if (size <= 0) return null;
        long first = 0, last = size - 1;
        if (header != null) {
            if (!header.startsWith("bytes=")) return null;
            String spec = header.substring(6).split(",")[0].trim();
            int dash = spec.indexOf('-');
            if (dash < 0) return null;
            try {
                if (dash == 0) {                       // last N bytes
                    first = Math.max(0, size - Long.parseLong(spec.substring(1)));
                } else {
                    first = Long.parseLong(spec.substring(0, dash));
                    if (dash < spec.length() - 1) {
                        last = Math.min(last, Long.parseLong(spec.substring(dash + 1)));
                    }
                }
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return first > last || first >= size ? null : new long[]{first, last};
    }
}
