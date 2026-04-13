package org.example;

import java.io.Serializable;

public class EmailDto implements Serializable {
    public int id;
    public String subject;
    public String content;

    public EmailDto(int id, String subject, String content) {
        this.id = id;
        this.subject = subject;
        this.content = content;
    }
}