/**
 * Server-side village simulation. A Village holds the durable state for one settlement.
 * VillageManager dispatches scheduled work in its dimension. Feature packages own the associated
 * domain rules, while book snapshots expose only the values needed by the client.
 */
package com.eli.townsfolk.village;
