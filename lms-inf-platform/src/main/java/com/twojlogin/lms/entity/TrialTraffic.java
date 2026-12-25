package com.twojlogin.lms.entity;

import jakarta.persistence.*;

@Entity
public class TrialTraffic {
    @Id
    public String channel;
    public long visits;
    public int spentCents;
}
