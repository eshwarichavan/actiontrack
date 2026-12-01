package com.actiontrack.model;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Root of the JSON store (spec §10). people = directory of all attendee full names (spec §6.2). */
public class StoreData {
    public static final int SCHEMA_VERSION = 1;

    public int schemaVersion = SCHEMA_VERSION;
    public String updatedAt;
    public List<String> people = new ArrayList<>();
    public TreeMap<String, Item> items = new TreeMap<>();
}
