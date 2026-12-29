package com.parihar.printport;

import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Saved PDF passwords behind a 4-digit code. The box it lives in is encrypted by the phone. */
final class Vault {
    interface Box { byte[] load() throws Exception; void save(byte[] b) throws Exception; }
    static final int MAX = 50;

    private final Box box; private byte[] salt = {}, hash = {}; private boolean open;
    private final List<String> list = new ArrayList<String>();

    Vault(Box b) {
        box = b;
        try {
            byte[] d = b.load(); if (d == null) return;
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(d));
            if (in.readInt() != 1) return;
            byte[] s = new byte[in.readUnsignedByte()]; in.readFully(s); byte[] h = new byte[in.readUnsignedByte()]; in.readFully(h);
            in.readInt(); in.readLong();   // once a waiting time
            for (int n = in.readInt(); n > 0; n--) list.add(in.readUTF());
            salt = s; hash = h;
        } catch (Exception e) { list.clear(); }
    }
    private void save() throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b);
        o.writeInt(1); o.writeByte(salt.length); o.write(salt); o.writeByte(hash.length); o.write(hash);
        o.writeInt(0); o.writeLong(0); o.writeInt(list.size()); for (String s : list) o.writeUTF(s);
        box.save(b.toByteArray());
    }
    private static byte[] mix(String code, byte[] salt) throws Exception {
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(new PBEKeySpec(code.toCharArray(), salt, 20000, 160)).getEncoded();
    }

    synchronized boolean hasCode() { return hash.length > 0; }
    synchronized boolean isOpen() { return open; }
    synchronized int size() { return list.size(); }
    synchronized void lock() { open = false; }

    /** A wrong code is only refused; there is no waiting time. */
    synchronized boolean enter(String code) throws Exception { return open = hasCode() && MessageDigest.isEqual(hash, mix(code, salt)); }
    /** The first code, or a new one once the old one has been entered. */
    synchronized boolean setCode(String code) throws Exception {
        if (!code.matches("[0-9]{4}") || hasCode() && !open) return false;
        byte[] s = new byte[16]; new SecureRandom().nextBytes(s); hash = mix(code, s); salt = s; save(); open = true; return true;
    }
    synchronized boolean add(String pw) throws Exception {
        if (!hasCode() || pw.isEmpty() || pw.length() > 200) return false;
        if (list.contains(pw)) return true;
        if (list.size() >= MAX) return false;
        list.add(0, pw); save(); return true;
    }
    synchronized void remove(int i) throws Exception { if (open && i >= 0 && i < list.size()) { list.remove(i); save(); } }
    synchronized String show(int i) { return open && i >= 0 && i < list.size() ? list.get(i) : ""; }
    synchronized List<String> all() { return open ? new ArrayList<String>(list) : new ArrayList<String>(); }
    /** The one that worked goes first next time. */
    synchronized void worked(String pw) throws Exception { if (list.indexOf(pw) > 0) { list.remove(pw); list.add(0, pw); save(); } }
    /** For a forgotten code: everything goes. */
    synchronized void wipe() throws Exception { list.clear(); salt = new byte[0]; hash = new byte[0]; open = false; save(); }
}
