package com.eldor.speedrunimpostor.game;

public enum GameState {
    /** No match in progress. */
    IDLE,
    /** Countdown before roles are revealed. */
    STARTING,
    /** Normal play. */
    RUNNING,
    /** A meeting (discussion, voting or results) is in progress. */
    MEETING
}
