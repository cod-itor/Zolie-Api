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

    record VideoInfo(String codec, String pixFmt, int width, int height, long bitRate, int durationMs) {

        int shortSide() {
            return Math.min(width, height);
        }
    }

    static VideoInfo probeVideo(Path workDir, Path input) throws IOException, InterruptedException {
        String output = run(workDir, "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
                "stream=codec_name,pix_fmt,width,height:format=bit_rate,duration", "-of", "json", input.toString());
        tools.jackson.databind.JsonNode json = new tools.jackson.databind.json.JsonMapper().readTree(output);
        tools.jackson.databind.JsonNode stream = json.path("streams").path(0);
        tools.jackson.databind.JsonNode format = json.path("format");
        return new VideoInfo(stream.path("codec_name").asString(""), stream.path("pix_fmt").asString(""),
                stream.path("width").asInt(0), stream.path("height").asInt(0),
                Long.parseLong(format.path("bit_rate").asString("0")),
                (int) Math.round(Double.parseDouble(format.path("duration").asString("0")) * 1000));
    }

    static boolean moovBeforeMdat(Path file) throws IOException {
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(file.toFile(), "r")) {
            long position = 0;
            long length = in.length();
            byte[] header = new byte[16];
            while (position + 8 <= length) {
                in.seek(position);
                in.readFully(header, 0, 8);
                long size = ((header[0] & 0xFFL) << 24) | ((header[1] & 0xFFL) << 16) | ((header[2] & 0xFFL) << 8) | (header[3] & 0xFFL);
                String type = new String(header, 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
                if ("moov".equals(type)) {
                    return true;
                }
                if ("mdat".equals(type)) {
                    return false;
                }
                if (size == 1) {
                    in.readFully(header, 8, 8);
                    size = 0;
                    for (int i = 8; i < 16; i++) {
                        size = (size << 8) | (header[i] & 0xFFL);
                    }
                } else if (size == 0) {
                    return false;
                }
                if (size < 8) {
                    return false;
                }
                position += size;
            }
            return false;
        }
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
