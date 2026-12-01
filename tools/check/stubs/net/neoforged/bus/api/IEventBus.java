package net.neoforged.bus.api;
public interface IEventBus {
  <T extends Event> void addListener(Class<T> type, java.util.function.Consumer<T> c);
  <T extends Event> void addListener(java.util.function.Consumer<T> c);
  <T extends Event> void addListener(EventPriority p, java.util.function.Consumer<T> c);
  void register(Object o);
  <T extends Event> T post(T e);
}
