package es.umbrallogin;

import com.destroystokyo.paper.profile.CraftPlayerProfile;
import com.mojang.authlib.GameProfile;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.network.ChannelInitializeListenerHolder;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.event.*;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class Acceso extends JavaPlugin implements Listener {
  private static final Key CANAL = Key.key("umbrallogin:acceso");
  final Directorio directorio = new Directorio();
  final ExecutorService red =
      new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64));
  final Map<SocketAddress, Sesion> sesiones = new ConcurrentHashMap<>();
  private final Semaphore dialogos = new Semaphore(32);
  private Cuentas cuentas;
  private boolean onlineMode;
  private boolean premiumNotice;
  private ResourceBundle messages;
  OnlineLogin onlineLogin;

  String message(String key) {
    return messages.getString(key);
  }

  record Respuesta(String clave, String repetir) {}

  static final class Sesion {
    final String nombre;
    final GameProfile premium;
    volatile CompletableFuture<Respuesta> respuesta;
    volatile boolean admitida;
    volatile PlayerConfigurationConnection conexion;

    Sesion(String nombre, GameProfile premium) {
      this.nombre = nombre;
      this.premium = premium;
    }

    void cancelar() {
      var pendiente = respuesta;
      if (pendiente != null) pendiente.cancel(false);
    }

    UUID id() {
      return premium != null
          ? premium.id()
          : UUID.nameUUIDFromBytes(
              ("OfflinePlayer:" + nombre.toLowerCase(Locale.ROOT))
                  .getBytes(StandardCharsets.UTF_8));
    }
  }

  @Override
  public void onEnable() {
    onlineMode = getServer().getOnlineMode();
    saveDefaultConfig();
    String language = getConfig().getString("language", "en").toLowerCase(Locale.ROOT);
    if (!Set.of("en", "es", "pt", "fr").contains(language)) {
      getLogger().warning("Unknown language: " + language + ". Using English.");
      language = "en";
    }
    messages = ResourceBundle.getBundle("messages", Locale.forLanguageTag(language),
        getClass().getClassLoader(), ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    premiumNotice = getConfig().getBoolean("premium-notice", true);
    getServer().getPluginManager().registerEvents(this, this);

    try {
      if (onlineMode) onlineLogin = new OnlineLogin();
      var actual = getDataFolder().toPath();
      var anterior = actual.resolveSibling("AntesDelMundo");
      boolean tieneAnterior = java.nio.file.Files.exists(anterior.resolve("cuentas.db"));
      if (tieneAnterior && java.nio.file.Files.exists(actual.resolve("cuentas.db"))) {
        throw new IllegalStateException(
            "Two accounts databases exist. Select one before starting.");
      }
      cuentas = new Cuentas(tieneAnterior ? anterior : actual);
      ChannelInitializeListenerHolder.addListener(
          CANAL,
          ch -> ch.pipeline().addBefore("packet_handler", "umbrallogin", new Negociacion(this)));
    } catch (Exception | LinkageError fallo) {
      getLogger().severe("Startup failed: " + fallo + ". Connections will be rejected.");
    }
  }

  @Override
  public void onDisable() {
    ChannelInitializeListenerHolder.removeListener(CANAL);
    sesiones.values().forEach(Sesion::cancelar);
    red.shutdownNow();
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void perfil(AsyncPlayerPreLoginEvent evento) {

    var s = sesiones.get(evento.getConnection().getClientAddress());
    if (s == null || !s.nombre.equals(evento.getName())) {
      evento.disallow(
          AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
          Component.text(message("unverified")));
      return;
    }
    evento.setPlayerProfile(
        CraftPlayerProfile.asBukkitCopy(
            s.premium != null ? s.premium : new GameProfile(s.id(), s.nombre)));
  }

  @EventHandler
  public void configurar(AsyncPlayerConnectionConfigureEvent evento) {

    var c = evento.getConnection();
    var s = sesiones.get(c.getClientAddress());
    if (s == null || !s.id().equals(c.getProfile().getId())) {
      c.disconnect(Component.text(message("unverified")));
      return;
    }
    if (s.premium != null || s.admitida) return;
    if (!dialogos.tryAcquire()) {
      c.disconnect(Component.text(message("busy")));
      return;
    }
    try {
      boolean alta = !cuentas.existe(s.nombre);
      var pendiente = new CompletableFuture<Respuesta>();
      s.respuesta = pendiente;
      s.conexion = c;
      if (!c.isConnected()) return;
      c.getAudience().showDialog(menu(alta));
      var r = pendiente.get(75, TimeUnit.SECONDS);
      if (!c.isConnected()
          || (alta && !Objects.equals(r.clave(), r.repetir()))
          || !cuentas.verificar(s.nombre, r.clave(), alta))
        c.disconnect(Component.text(message("invalid")));
      else {
        s.admitida = true;
        c.getAudience().closeDialog();
      }
    } catch (TimeoutException e) {
      c.disconnect(Component.text(message("expired")));
    } catch (Exception e) {
      if (c.isConnected()) c.disconnect(Component.text(message("interrupted")));
    } finally {
      s.conexion = null;
      s.respuesta = null;
      dialogos.release();
    }
  }

  @EventHandler
  public void recibir(PlayerCustomClickEvent evento) {
    if (!CANAL.equals(evento.getIdentifier())
        || !(evento.getCommonConnection() instanceof PlayerConfigurationConnection c)) return;
    var s = sesiones.get(c.getClientAddress());
    var vista = evento.getDialogResponseView();
    if (s == null || s.conexion != c || vista == null) return;
    var pendiente = s.respuesta;
    if (pendiente != null)
      pendiente.complete(new Respuesta(vista.getText("clave"), vista.getText("repetir")));
  }

  @EventHandler
  public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
    var session = sesiones.get(event.getPlayer().getAddress());
    if (!premiumNotice || session == null || session.premium == null
        || !session.id().equals(event.getPlayer().getUniqueId())) return;
    event.getPlayer().showTitle(net.kyori.adventure.title.Title.title(
        Component.text(message("premium.title"), net.kyori.adventure.text.format.NamedTextColor.GREEN),
        Component.empty(), net.kyori.adventure.title.Title.Times.times(
            java.time.Duration.ZERO, java.time.Duration.ofMillis(1200), java.time.Duration.ofMillis(250))));
  }

  private Dialog menu(boolean alta) {
    var campos = new ArrayList<DialogInput>();
    campos.add(
        DialogInput.text(
            "clave", 230, Component.text(message("password")), true, "", 96, null));
    if (alta)
      campos.add(
          DialogInput.text(
              "repetir", 230, Component.text(message("repeat")), true, "", 96, null));
    var base =
        DialogBase.builder(Component.text(message(alta ? "register.title" : "login.title"), net.kyori.adventure.text.format.TextColor.color(0xb875ff)))
            .canCloseWithEscape(false)
            .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE)
            .body(
                List.of(
                    DialogBody.plainMessage(
                        Component.text(
                            message(alta ? "register.help" : "login.help")))))
            .inputs(campos)
            .build();
    var boton =
        ActionButton.create(
            Component.text(message(alta ? "register.button" : "login.button")),
            null,
            180,
            DialogAction.customClick(CANAL, null));
    return Dialog.create(f -> f.empty().base(base).type(DialogType.notice(boton)));
  }
}

