-- New registrations store one spread in passport_page_2; old pending requests retain both photos.
alter table registration_requests
    drop constraint registration_requests_check4,
    drop constraint registration_requests_check5,
    add constraint registration_passport_optional_page3_key
        check ((passport_page_3 is null) = (passport_page_3_wrapped_key is null)),
    add constraint registration_passport_page3_pending_only
        check (status = 'PENDING' or passport_page_3 is null);
