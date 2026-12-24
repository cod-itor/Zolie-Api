package com.example.zolieapi.service.impl;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

final class FfmpegSupport {

    static final String SCALE_SHORT_SIDE_TO_720 =
            "scale='if(gt(iw,ih),-2,trunc(min(720,iw)/2)*2)':'if(gt(iw,ih),trunc(min(720,ih)/2)*2,-2)'";
    static final String SCALE_LONG_SIDE_TO_720 =
            "scale='if(gt(iw,ih),min(720,iw),-2)':'if(gt(iw,ih),-2,min(720,ih))'";

    private static final String HDR_TO_SDR = "zscale=tin=%s:min=bt2020nc:pin=bt2020:rin=tv:t=linear:npl=100,"
            + "format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv";
    private static final long PROCESS_TIMEOUT_SECONDS = 300;

    private FfmpegSupport() {
    }

    static String hdrToSdr(String transfer) {
        return HDR_TO_SDR.formatted(transfer);
    }

    static String seconds(int millis) {
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0);
    }

    static String hdrTransfer(Path workDir, Path input) throws InterruptedException {
        try {
            String transfer = run(workDir, "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
                    "stream=color_transfer", "-of", "default=noprint_wrappers=1:nokey=1", input.toString()).trim();
            return transfer.equals("arib-std-b67") || transfer.equals("smpte2084") ? transfer : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static int probeDurationMs(Path workDir, Path input) throws IOException, InterruptedException {
        String seconds = run(workDir, "ffprobe", "-v", "error", "-show_entries", "format=duration", "-of",
                "default=noprint_wrappers=1:nokey=1", input.toString());
        return (int) Math.round(Double.parseDouble(seconds.trim()) * 1000);
    }

    static String run(Path workDir, String... command) throws IOException, InterruptedException {
        Path log = Files.createTempFile(workDir, "process-", ".log");
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        if (!process.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException(command[0] + " timed out");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(command[0] + " exited with code " + process.exitValue());
        }
        return Files.readString(log);
    }

    static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }
}
