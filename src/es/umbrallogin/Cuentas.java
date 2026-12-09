package es.umbrallogin;

import java.nio.file.Path;
import java.security.*;
import java.sql.*;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Cuentas {
  private final String url;
  private final SecureRandom azar = new SecureRandom();

  Cuentas(Path directorio) throws Exception {
    java.nio.file.Files.createDirectories(directorio);
    url = "jdbc:sqlite:" + directorio.resolve("cuentas.db").toAbsolutePath();
    try (var db = DriverManager.getConnection(url);
        var s = db.createStatement()) {
      s.executeUpdate(
          "CREATE TABLE IF NOT EXISTS cuentas (nombre TEXT PRIMARY KEY COLLATE NOCASE, sal BLOB NOT"
              + " NULL, hash BLOB NOT NULL, intentos INTEGER NOT NULL DEFAULT 0, espera INTEGER NOT"
              + " NULL DEFAULT 0)");
    }
  }

  boolean existe(String nombre) throws SQLException {
    try (var db = DriverManager.getConnection(url);
        var s = db.prepareStatement("SELECT 1 FROM cuentas WHERE nombre=?")) {
      s.setString(1, nombre);
      return s.executeQuery().next();
    }
  }

  private byte[] derivar(String clave, byte[] sal) throws GeneralSecurityException {
    var chars = clave.toCharArray();
    var spec = new PBEKeySpec(chars, sal, 600000, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } finally {
      spec.clearPassword();
      Arrays.fill(chars, '\0');
    }
  }

  boolean verificar(String nombre, String clave, boolean alta) throws Exception {
    if (clave == null || clave.length() < 10 || clave.length() > 96) return false;
    try (var db = DriverManager.getConnection(url)) {
      if (alta) {
        byte[] sal = new byte[16];
        azar.nextBytes(sal);
        try (var s =
            db.prepareStatement("INSERT OR IGNORE INTO cuentas(nombre,sal,hash) VALUES(?,?,?)")) {
          s.setString(1, nombre);
          s.setBytes(2, sal);
          s.setBytes(3, derivar(clave, sal));
          return s.executeUpdate() == 1;
        }
      }
      byte[] sal, hash;
      try (var s = db.prepareStatement("SELECT sal,hash,espera FROM cuentas WHERE nombre=?")) {
        s.setString(1, nombre);
        var r = s.executeQuery();
        if (!r.next() || r.getLong(3) > System.currentTimeMillis()) return false;
        sal = r.getBytes(1);
        hash = r.getBytes(2);
      }
      boolean ok = MessageDigest.isEqual(hash, derivar(clave, sal));
      String sql =
          ok
              ? "UPDATE cuentas SET intentos=0,espera=0 WHERE nombre=? AND espera<=?"
              : "UPDATE cuentas SET espera=CASE WHEN intentos>=4 THEN ? ELSE espera"
                    + " END,intentos=(intentos+1)%5 WHERE nombre=? AND espera<=?";
      try (var s = db.prepareStatement(sql)) {
        long ahora = System.currentTimeMillis();
        int indice = 1;
        if (!ok) s.setLong(indice++, ahora + 60000);
        s.setString(indice++, nombre);
        s.setLong(indice, ahora);
        return s.executeUpdate() == 1 && ok;
      }
    }
  }
}
