package studio.vack.vworld.world;

/** Typed failure reasons for world lifecycle operations; commands should not parse English messages. */
public final class WorldOperationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Code {
        INVALID_NAME,
        ALREADY_LOADED,
        ALREADY_MANAGED,
        FOLDER_EXISTS,
        FOLDER_MISSING,
        NOT_MANAGED,
        NOT_LOADED,
        PRIMARY_WORLD_PROTECTED,
        WORLD_HAS_PLAYERS,
        INITIALIZATION_FAILED,
        REGISTRY_SAVE_FAILED,
        ROLLBACK_FAILED,
        WORLD_STILL_LOADED,
        WORLD_BUSY,
        NOT_A_WORLD_FOLDER,
        DUPLICATE_WORLD_ID,
        TYPE_MISMATCH,
        DELETE_FAILED,
        UNSUPPORTED,
        TRASH_ENTRY_NOT_FOUND,
        TRASH_ENTRY_AMBIGUOUS,
        TRASH_TARGET_EXISTS,
        TRASH_WORLD_LOADED,
        TRASH_WORLD_MANAGED,
        TRASH_TARGET_INVALID,
        TRASH_RESTORE_FAILED,
        TRASH_PURGE_FAILED
    }

    private final Code code;

    public WorldOperationException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public WorldOperationException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
