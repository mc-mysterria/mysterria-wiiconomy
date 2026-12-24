package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.Gson;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Posts lines to a Discord webhook. Lines that come close together share a message, and nothing is dropped while
 * Discord is out of reach or asks for a pause, up to {@link #MOST_WAITING} lines. Without a link file it does nothing.
 */
final class DiscordQueue {

    private static final int LONGEST = 1900;
    private static final int MOST_WAITING = 500;
    private static final int TOO_MANY_REQUESTS = 429;

    private final Path linkFile;
    private final Logger logger;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Deque<String> waiting = new ArrayDeque<>();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "WIIC-Discord");
        thread.setDaemon(true);
        return thread;
    });
    private int dropped;
    private long notBefore;
    private boolean complained;

    DiscordQueue(Path linkFile, Logger logger) {
        this.linkFile = linkFile;
        this.logger = logger;
        sender.scheduleWithFixedDelay(this::send, 2, 2, TimeUnit.SECONDS);
    }

    synchronized void add(String line) {
        waiting.addLast(line.length() > LONGEST ? line.substring(0, LONGEST) : line);
        if (waiting.size() > MOST_WAITING) {
            waiting.removeFirst();
            dropped++;
        }
    }

    void stop() {
        sender.shutdown();
        try {
            if (sender.awaitTermination(5, TimeUnit.SECONDS)) send();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void send() {
        if (System.currentTimeMillis() < notBefore) return;
        List<String> batch = next();
        if (batch.isEmpty()) return;
        try {
            String link = Files.exists(linkFile) ? Files.readString(linkFile).trim() : "";
            if (link.isEmpty() || post(link, String.join("\n", batch))) done(batch.size());
        } catch (IOException | RuntimeException e) {
            // The message of e can hold the link, which is a secret.
            complain("Discord can't be reached (" + e.getClass().getSimpleName() + "), ledger alerts wait");
            notBefore = System.currentTimeMillis() + 30_000;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** True when the message is dealt with, false to try it again later. */
    private boolean post(String link, String content) throws IOException, InterruptedException {
        String body = new Gson().toJson(Map.of("username", "WIIC Ledger", "content", content,
                "allowed_mentions", Map.of("parse", List.of())));
        HttpResponse<Void> answer = http.send(HttpRequest.newBuilder(URI.create(link))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.discarding());
        int status = answer.statusCode();
        if (status == TOO_MANY_REQUESTS || status >= 500) {
            double seconds = answer.headers().firstValue("Retry-After").map(Double::parseDouble).orElse(10.0);
            notBefore = System.currentTimeMillis() + (long) (seconds * 1000);
            return false;
        }
        if (status >= 400) complain("Discord refused a ledger alert (" + status + "). Is the link in " + linkFile.getFileName() + " right?");
        else complained = false;
        return true;
    }

    private synchronized List<String> next() {
        List<String> batch = new java.util.ArrayList<>();
        int length = 0;
        if (dropped > 0) {
            waiting.addFirst(dropped + " older alerts didn't fit here, see /ledger alerts");
            dropped = 0;
        }
        for (String line : waiting) {
            length += line.length() + 1;
            if (length > LONGEST + 1) break;
            batch.add(line);
        }
        return batch;
    }

    private synchronized void done(int lines) {
        for (int i = 0; i < lines && !waiting.isEmpty(); i++) waiting.removeFirst();
    }

    private void complain(String problem) {
        if (!complained) logger.warning(problem);
        complained = true;
    }
}
