package cn.nicoppa.minecraft.craftenginereflection;

record StateTag(StateTag.Access access, Object tag) implements BlockEntityData {
    record Access(Bindings.Call getInt, Bindings.Call getLong, Bindings.Call getString, Bindings.Call getBoolean,
                  Bindings.Call putInt, Bindings.Call putLong, Bindings.Call putString, Bindings.Call putBoolean) {
        Access(Class<?> tag) {
            this(Bindings.virtualCall(tag, "getInt", String.class, int.class),
                    Bindings.virtualCall(tag, "getLong", String.class, long.class),
                    Bindings.virtualCall(tag, "getString", String.class, String.class),
                    Bindings.virtualCall(tag, "getBoolean", String.class, boolean.class),
                    Bindings.virtualCall(tag, "putInt", String.class, int.class),
                    Bindings.virtualCall(tag, "putLong", String.class, long.class),
                    Bindings.virtualCall(tag, "putString", String.class, String.class),
                    Bindings.virtualCall(tag, "putBoolean", String.class, boolean.class));
        }
    }

    @Override
    public int getInt(String key, int fallback) {
        return (int) this.access.getInt.call(this.tag, key, fallback);
    }

    @Override
    public long getLong(String key, long fallback) {
        return (long) this.access.getLong.call(this.tag, key, fallback);
    }

    @Override
    public String getString(String key, String fallback) {
        return (String) this.access.getString.call(this.tag, key, fallback);
    }

    @Override
    public boolean getBoolean(String key, boolean fallback) {
        return (boolean) this.access.getBoolean.call(this.tag, key, fallback);
    }

    @Override
    public void putInt(String key, int value) {
        this.access.putInt.call(this.tag, key, value);
    }

    @Override
    public void putLong(String key, long value) {
        this.access.putLong.call(this.tag, key, value);
    }

    @Override
    public void putString(String key, String value) {
        this.access.putString.call(this.tag, key, value);
    }

    @Override
    public void putBoolean(String key, boolean value) {
        this.access.putBoolean.call(this.tag, key, value);
    }
}
