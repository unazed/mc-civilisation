package net.neoforged.fml; import net.neoforged.fml.config.*; import java.util.function.Supplier;
public abstract class ModContainer { public void registerConfig(ModConfig.Type t, IConfigSpec spec){} public <T extends IExtensionPoint> void registerExtensionPoint(Class<T> point, Supplier<T> ext){} public <T extends IExtensionPoint> void registerExtensionPoint(Class<T> point, T ext){} }
