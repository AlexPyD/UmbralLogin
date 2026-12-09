package es.umbrallogin;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/** Paper 1.21.11 bridge. Keeps the server-wide authentication setting intact. */
final class OnlineLogin {
  private final Method preLogin;
  private final Method startVerification;

  OnlineLogin() throws ReflectiveOperationException {
    var type = ServerLoginPacketListenerImpl.class;
    preLogin = type.getDeclaredMethod("callPlayerPreLoginEvents", GameProfile.class);
    startVerification = type.getDeclaredMethod("startClientVerification", GameProfile.class);
    preLogin.setAccessible(true);
    startVerification.setAccessible(true);
  }

  GameProfile check(ServerLoginPacketListenerImpl listener, GameProfile profile) throws ReflectiveOperationException {
    return (GameProfile) preLogin.invoke(listener, profile);
  }

  void finish(ServerLoginPacketListenerImpl listener, GameProfile profile) {
    if (!listener.isAcceptingMessages()) return;
    try {
      startVerification.invoke(listener, profile);
    } catch (ReflectiveOperationException failure) {
      listener.disconnect(Component.literal("Unable to initialize login."));
    }
  }
}
