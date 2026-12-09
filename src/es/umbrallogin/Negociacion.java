package es.umbrallogin;

import com.mojang.authlib.GameProfile;
import io.netty.channel.*;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.util.Crypt;

final class Negociacion extends ChannelInboundHandlerAdapter {
  private static final SecureRandom AZAR = new SecureRandom();
  private final Acceso plugin;
  private ServerboundHelloPacket inicio;
  private byte[] reto;
  private UUID esperada;
  private boolean negociando;

  Negociacion(Acceso plugin) {
    this.plugin = plugin;
  }

  @Override
  public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
    if (msg instanceof ServerboundHelloPacket hola) {
      if (negociando || !hola.name().matches("[A-Za-z0-9_]{3,16}")) {
        ctx.close();
        return;
      }
      negociando = true;
      inicio = hola;
      tarea(
          ctx,
          () -> plugin.directorio.buscar(hola.name()),
          uuid -> {
            esperada = uuid;
            reto = new byte[16];
            AZAR.nextBytes(reto);
            var pub = MinecraftServer.getServer().getKeyPair().getPublic().getEncoded();
            ctx.writeAndFlush(new ClientboundHelloPacket("", pub, reto, uuid != null));
          });
    } else if (msg instanceof ServerboundKeyPacket respuesta && negociando) {
      if (reto == null) {
        ctx.close();
        return;
      }
      byte[] desafio = reto;
      reto = null;
      var servidor = MinecraftServer.getServer();
      var par = servidor.getKeyPair();
      try {
        if (!respuesta.isChallengeValid(desafio, par.getPrivate())) {
          ctx.close();
          return;
        }
        var clave = respuesta.getSecretKey(par.getPrivate());
        ctx.pipeline().get(Connection.class).setEncryptionKey(clave);
        if (esperada == null) continuar(ctx, null);
        else {
          var hash = new BigInteger(Crypt.digestData("", par.getPublic(), clave)).toString(16);
          tarea(
              ctx,
              () -> {
                var r =
                    servidor.services().sessionService().hasJoinedServer(inicio.name(), hash, null);
                if (r == null
                    || !esperada.equals(r.profile().id())
                    || !inicio.name().equalsIgnoreCase(r.profile().name()))
                  throw new SecurityException();
                return r.profile();
              },
              perfil -> continuar(ctx, perfil));
        }
      } catch (Exception fallo) {
        ctx.close();
      }
    } else if (negociando) ctx.close();
    else ctx.fireChannelRead(msg);
  }

  private <T> void tarea(ChannelHandlerContext ctx, Callable<T> trabajo, Consumer<T> listo) {
    try {
      plugin.red.execute(
          () -> {
            try {
              T valor = trabajo.call();
              ctx.executor()
                  .execute(
                      () -> {
                        if (!ctx.channel().isActive()) return;
                        if (!plugin.isEnabled()) {
                          ctx.close();
                          return;
                        }
                        try {
                          listo.accept(valor);
                        } catch (RuntimeException fallo) {
                          ctx.close();
                        }
                      });
            } catch (Exception fallo) {
              ctx.executor().execute(() -> rechazar(ctx));
            }
          });
    } catch (RejectedExecutionException ocupado) {
      rechazar(ctx);
    }
  }

  private void rechazar(ChannelHandlerContext ctx) {
    if (ctx.channel().isActive())
      ctx.writeAndFlush(
              new ClientboundLoginDisconnectPacket(
                  Component.literal(
                      plugin.message("verification.failed"))))
          .addListener(ChannelFutureListener.CLOSE);
  }

  private void continuar(ChannelHandlerContext ctx, GameProfile perfil) {
    var direccion = ctx.channel().remoteAddress();
    var sesion = new Acceso.Sesion(inicio.name(), perfil);
    plugin.sesiones.put(direccion, sesion);
    ctx.channel()
        .closeFuture()
        .addListener(
            f -> {
              plugin.sesiones.remove(direccion, sesion);
              sesion.cancelar();
            });
    if (plugin.onlineLogin == null) {
      ctx.pipeline().remove(this);
      ctx.fireChannelRead(inicio);
      return;
    }

    var connection = ctx.pipeline().get(Connection.class);
    if (!(connection.getPacketListener() instanceof ServerLoginPacketListenerImpl listener)
        || listener.state != ServerLoginPacketListenerImpl.State.HELLO) {
      ctx.close();
      return;
    }
    listener.requestedUsername = inicio.name();
    listener.requestedUuid = sesion.id();
    listener.state = ServerLoginPacketListenerImpl.State.AUTHENTICATING;
    var authenticated = perfil != null ? perfil : new GameProfile(sesion.id(), inicio.name());
    tarea(ctx, () -> plugin.onlineLogin.check(listener, authenticated), resolved -> {
      if (!sesion.id().equals(resolved.id())) {
        rechazar(ctx);
        return;
      }
      ctx.pipeline().remove(this);
      plugin.onlineLogin.finish(listener, resolved);
    });
  }
}

