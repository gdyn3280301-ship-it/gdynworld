package com.gaodynasty.gdynworld.internal.client.control;

/**
 * Marker for screens that belong to control mode. Control mode (camera, selection) stays alive
 * while any such screen is open, so moving between them (e.g. map view ↔ inventory) doesn't
 * reset the camera.
 */
public interface ControlLayer {
}
