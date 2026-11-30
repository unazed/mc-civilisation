package net.neoforged.bus.api; public interface ICancellableEvent { default void setCanceled(boolean c){} default boolean isCanceled(){return false;} }
