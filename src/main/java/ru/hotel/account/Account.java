package ru.hotel.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Учетная запись гостиницы. */
@Entity
@Table(name = "users")
public class Account {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "role_id")
    private Role role;

    @Column(nullable = false)
    private String email;

    @Column(length = 32)
    private String loginName;

    @Column(nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private boolean enabled = true;

    protected Account() {
    }

    Account(Role role, String email, String fullName, String passwordHash, String loginName) {
        this.role = role;
        this.email = email;
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.loginName = loginName;
    }

    void update(Role newRole, String newName, boolean active) {
        role = newRole;
        fullName = newName;
        enabled = active;
    }

    public Long id() { return id; }
    public String email() { return email; }
    public String fullName() { return fullName; }
    public String role() { return role.code(); }
    public String roleName() { return role.name(); }
    public boolean enabled() { return enabled; }
    String passwordHash() { return passwordHash; }
}
