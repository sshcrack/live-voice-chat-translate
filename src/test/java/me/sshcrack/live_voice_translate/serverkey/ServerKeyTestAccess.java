package me.sshcrack.live_voice_translate.serverkey;

/** Package access for tests outside this package. */
public final class ServerKeyTestAccess {

    private ServerKeyTestAccess() {
    }

    /** A service with the real minter (calls Google) and the given key. */
    public static ServerKeyService realService(String apiKey) {
        ServerKeyService service = new ServerKeyService(ServerKeyService::mintLocked,
            r -> new Thread(r, "serverkey-test").start(), System::currentTimeMillis);
        service.configure(new ServerKeyConfig(apiKey, ServerKeyConfig.DEFAULT_TOKENS_PER_PLAYER_PER_HOUR, false));
        return service;
    }

    public static String mint(String apiKey, String model, String language, boolean echo) throws Exception {
        return ServerKeyService.mintLocked(apiKey, model, language, echo);
    }
}
