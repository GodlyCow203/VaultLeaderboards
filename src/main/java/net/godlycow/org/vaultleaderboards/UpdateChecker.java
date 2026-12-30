package net.godlycow.org.vaultleaderboards;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class UpdateChecker {
   private static final URI VERSIONS = URI.create("https://api.modrinth.com/v2/project/qlRnqYv7/version");
   private static final String DOWNLOAD = "https://modrinth.com/plugin/vaultleaderboards/version/";

   private final String currentVersion;
   private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
   private volatile String latestVersion;

   public UpdateChecker(String currentVersion) {
      this.currentVersion = currentVersion;
   }

   public CompletableFuture<Void> check() {
      HttpRequest request = HttpRequest.newBuilder(VERSIONS)
              .header("User-Agent", "VaultLeaderboards/" + currentVersion)
              .timeout(Duration.ofSeconds(10))
              .build();
      return client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenAccept(response -> {
         if (response.statusCode() != 200) {
            throw new IllegalStateException("Modrinth returned HTTP " + response.statusCode());
         }
         JsonArray versions = JsonParser.parseString(response.body()).getAsJsonArray();
         if (!versions.isEmpty()) {
            latestVersion = versions.get(0).getAsJsonObject().get("version_number").getAsString();
         }
      });
   }

   /** @return the newest published version, or null if no check has succeeded yet */
   public String latestVersion() {
      return latestVersion;
   }

   public String downloadUrl() {
      return DOWNLOAD + latestVersion;
   }

   public boolean updateAvailable() {
      return latestVersion != null && compare(latestVersion, currentVersion) > 0;
   }

   static int compare(String a, String b) {
      String[] left = a.split("[^0-9]+");
      String[] right = b.split("[^0-9]+");
      for (int i = 0; i < Math.max(left.length, right.length); i++) {
         int diff = Integer.compare(part(left, i), part(right, i));
         if (diff != 0) return diff;
      }
      return 0;
   }

   private static int part(String[] parts, int index) {
      return index < parts.length && !parts[index].isEmpty() ? Integer.parseInt(parts[index]) : 0;
   }
}
