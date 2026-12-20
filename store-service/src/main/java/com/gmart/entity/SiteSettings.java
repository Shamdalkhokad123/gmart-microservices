package com.gmart.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.Date;

/** Singleton configuration row (id = 1) storing admin-controlled footer & site details JSON. */
@Entity
@Table(name = "site_settings")
public class SiteSettings {

    @Id
    private Integer id = 1;

    @Column(name = "config_json", nullable = false, columnDefinition = "TEXT")
    private String configJson = "{}";

    @Column(name = "updated_at")
    private Date updatedAt;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }

    public Date getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Date updatedAt) { this.updatedAt = updatedAt; }

    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
}
