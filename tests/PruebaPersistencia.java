package es.umbrallogin;

import java.nio.file.Files;
import java.sql.DriverManager;

public class PruebaPersistencia {
  static void comprobar(boolean ok) {
    if (!ok) throw new AssertionError();
  }

  public static void main(String[] args) throws Exception {
    var dir = Files.createTempDirectory("umbrallogin-cuentas-");
    var c = new Cuentas(dir);
    String nombre = "Invitado", clave = "EjemploLocal2026";
    comprobar(c.verificar(nombre, clave, true));
    comprobar(!c.verificar(nombre, "OtraClave2026", true));
    var reabierta = new Cuentas(dir);
    comprobar(reabierta.verificar("INVITADO", clave, false));
    for (int i = 0; i < 5; i++) comprobar(!reabierta.verificar(nombre, "DistintaClave2026", false));
    comprobar(!reabierta.verificar(nombre, clave, false));
    try (var db =
            DriverManager.getConnection(
                "jdbc:sqlite:" + dir.resolve("cuentas.db").toAbsolutePath());
        var s = db.createStatement();
        var r = s.executeQuery("SELECT espera,length(sal),length(hash) FROM cuentas")) {
      comprobar(
          r.next()
              && r.getLong(1) > System.currentTimeMillis()
              && r.getInt(2) == 16
              && r.getInt(3) == 32);
    }
    Files.delete(dir.resolve("cuentas.db"));
    Files.delete(dir);
    System.out.println("OK persistencia, duplicados, mayúsculas, bloqueo y formato almacenado");
  }
}
