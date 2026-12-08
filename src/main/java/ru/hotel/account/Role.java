package ru.hotel.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Роль, созданная при установке базы. */
@Entity
@Table(name = "roles")
public class Role {
    @Id
    private Long id;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    protected Role() {
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }
}
