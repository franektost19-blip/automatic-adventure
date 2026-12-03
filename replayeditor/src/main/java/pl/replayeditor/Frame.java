package pl.replayeditor;
/** Jedna klatka nagrania (1 tick = 1/20 s). */
public record Frame(double x, double y, double z, float yaw, float pitch) {}
