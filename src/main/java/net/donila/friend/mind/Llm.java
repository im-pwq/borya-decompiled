package net.donila.friend.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Llm {
   private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
      Thread t = new Thread(runnable, "mcfriend-mind");
      t.setDaemon(true);
      return t;
   });

   private Llm() {
   }

   public static CompletableFuture<String> ask(Llm.Settings settings, String system, String user) {
      return CompletableFuture.supplyAsync(() -> call(settings, system, user), POOL);
   }

   private static String call(Llm.Settings settings, String system, String user) {
      byte[] body = buildBody(settings, system, user).getBytes(StandardCharsets.UTF_8);
      HttpURLConnection connection = null;

      String var6;
      try {
         connection = (HttpURLConnection)URI.create(settings.url()).toURL().openConnection();
         connection.setRequestMethod("POST");
         connection.setDoOutput(true);
         connection.setConnectTimeout(5000);
         connection.setReadTimeout(settings.timeoutSeconds() * 1000);
         connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
         connection.setFixedLengthStreamingMode(body.length);

         try (OutputStream out = connection.getOutputStream()) {
            out.write(body);
         }

         int code = connection.getResponseCode();
         if (code != 200) {
            throw new Llm.LlmUnavailable("модель ответила кодом " + code + ": " + shorten(read(connection.getErrorStream())));
         }

         var6 = extractText(read(connection.getInputStream()));
      } catch (Llm.LlmUnavailable var16) {
         throw var16;
      } catch (Exception var17) {
         throw new Llm.LlmUnavailable("не достучался до модели: " + var17, var17);
      } finally {
         if (connection != null) {
            connection.disconnect();
         }
      }

      return var6;
   }

   private static String read(InputStream in) throws Exception {
      if (in == null) {
         return "";
      } else {
         InputStream stream = in;

         String var3;
         try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            stream.transferTo(buffer);
            var3 = buffer.toString(StandardCharsets.UTF_8);
         } catch (Throwable var5) {
            if (in != null) {
               try {
                  stream.close();
               } catch (Throwable var4) {
                  var5.addSuppressed(var4);
               }
            }

            throw var5;
         }

         if (in != null) {
            in.close();
         }

         return var3;
      }
   }

   private static String buildBody(Llm.Settings settings, String system, String user) {
      JsonArray messages = new JsonArray();
      messages.add(message("system", system));
      messages.add(message("user", user));
      JsonObject root = new JsonObject();
      root.addProperty("model", settings.model());
      root.addProperty("temperature", settings.temperature());
      root.addProperty("max_tokens", settings.maxTokens());
      root.addProperty("stream", false);
      root.add("messages", messages);
      return root.toString();
   }

   private static JsonObject message(String role, String content) {
      JsonObject m = new JsonObject();
      m.addProperty("role", role);
      m.addProperty("content", content);
      return m;
   }

   private static String extractText(String json) {
      try {
         JsonObject root = JsonParser.parseString(json).getAsJsonObject();
         JsonArray choices = root.getAsJsonArray("choices");
         if (choices != null && !choices.isEmpty()) {
            String text = choices.get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
            return tidy(text);
         } else {
            throw new Llm.LlmUnavailable("модель вернула пустой ответ");
         }
      } catch (Llm.LlmUnavailable var4) {
         throw var4;
      } catch (Exception var5) {
         throw new Llm.LlmUnavailable("не разобрал ответ модели: " + shorten(json), var5);
      }
   }

   private static String tidy(String raw) {
      String text = raw.strip();

      while (text.length() > 1 && (text.startsWith("\"") && text.endsWith("\"") || text.startsWith("«") && text.endsWith("»"))) {
         text = text.substring(1, text.length() - 1).strip();
      }

      while (text.startsWith("—") || text.startsWith("–") || text.startsWith("-")) {
         text = text.substring(1).strip();
      }

      return text;
   }

   private static String shorten(String s) {
      return s == null ? "(пусто)" : (s.length() > 200 ? s.substring(0, 200) + "…" : s);
   }

   public static class LlmUnavailable extends RuntimeException {
      public LlmUnavailable(String message) {
         super(message);
      }

      public LlmUnavailable(String message, Throwable cause) {
         super(message, cause);
      }
   }

   public record Settings(String url, String model, double temperature, int maxTokens, int timeoutSeconds) {
   }
}
