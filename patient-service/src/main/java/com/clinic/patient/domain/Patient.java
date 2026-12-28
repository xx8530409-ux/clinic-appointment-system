package com.clinic.patient.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@Entity
@Table(name = "patient")
public class Patient extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Keycloak Token {@code sub}; null until the patient links an account. Unique when present. */
    @Column(name = "keycloak_subject", unique = true, length = 255)
    private String keycloakSubject; // 登入帳號的身分編號，也就是之後 Keycloak Token 裡的 sub

    @NotBlank
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** Required: the clinic must be able to contact the patient (reminders, appointments). */
    @NotBlank
    @Column(name = "phone", nullable = false, length = 30)
    private String phone;

    /**
     * Contact email. Deliberately NOT unique: keycloakSubject is the identity
     * key, and unlinked patients may not have a verified/unique email yet.
     */
    @Email
    @Column(name = "email", length = 254)
    private String email;

    /** Required so age can be derived from the birth date (age itself is not stored). */
    @NotNull
    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate; // 年齡由生日即時計算

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", nullable = false, length = 20)
    private Gender gender;

    @Column(name = "active", nullable = false)
    private boolean active; // 病人資料目前是否啟用。停用時改成false，不要直接刪，因過去的提醒紀錄還要保留

    @Version
    @Column(name = "version")
    private Long version; //避免兩個人同時修改同一位病人資料時互相覆蓋

    protected Patient() {
    }

    public Patient(String keycloakSubject, String name, String phone, String email,
                   LocalDate birthDate, Gender gender, boolean active) {
        this.keycloakSubject = keycloakSubject;
        this.name = name;
        this.phone = phone;
        this.email = email;
        this.birthDate = birthDate;
        this.gender = gender;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getKeycloakSubject() {
        return keycloakSubject;
    }

    public String getName() {
        return name;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public Gender getGender() {
        return gender;
    }

    public boolean isActive() {
        return active;
    }

    public Long getVersion() {
        return version;
    }
}
