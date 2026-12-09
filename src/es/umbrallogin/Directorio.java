package es.umbrallogin;

import com.google.gson.JsonParser;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;

final class Directorio {
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

  UUID buscar(String nombre) throws Exception {
    var url =
        URI.create("https://api.minecraftservices.com/minecraft/profile/lookup/name/" + nombre);
    var peticion = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(6)).GET().build();
    var r = http.send(peticion, HttpResponse.BodyHandlers.ofString());
    var json = JsonParser.parseString(r.body()).getAsJsonObject();
    if (r.statusCode() == 404
        && json.has("errorMessage")
        && json.has("path")
        && url.getPath().equals(json.get("path").getAsString())
        && json.get("errorMessage")
            .getAsString()
            .equals("Couldn't find any profile with name " + nombre)) return null;
    if (r.statusCode() != 200 || !nombre.equalsIgnoreCase(json.get("name").getAsString()))
      throw new java.io.IOException("Respuesta no concluyente del directorio");
    return com.mojang.util.UndashedUuid.fromStringLenient(json.get("id").getAsString());
  }
}
