package cn.nicoppa.minecraft.craftenginereflection;

public interface BlockEntityData {
    int getInt(String key, int fallback);

    long getLong(String key, long fallback);

    String getString(String key, String fallback);

    boolean getBoolean(String key, boolean fallback);

    void putInt(String key, int value);

    void putLong(String key, long value);

    void putString(String key, String value);

    void putBoolean(String key, boolean value);
}
