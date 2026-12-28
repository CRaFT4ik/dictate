#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Access {
    CommandV,
    Accessibility,
    CopyOnly,
}

pub fn route(post: bool, trusted: bool) -> Access {
    if post {
        Access::CommandV
    } else if trusted {
        Access::Accessibility
    } else {
        Access::CopyOnly
    }
}

// AXMenuItemCmdModifiers omits Command. Zero means plain Command,
// while bit 3 means no Command. Do not select Paste and Match Style.
pub fn is_paste(title: &str, key: &str, modifiers: Option<i32>) -> bool {
    if title == "Вставить" || title.eq_ignore_ascii_case("Paste") {
        return true;
    }
    modifiers == Some(0) && key.eq_ignore_ascii_case("v")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_standard_paste_matches() {
        assert!(is_paste("Вставить", "", None));
        assert!(is_paste("Paste", "", None));
        assert!(is_paste("Coller", "v", Some(0)));
        assert!(!is_paste("Paste and Match Style", "V", Some(3)));
        assert!(!is_paste("Other", "V", Some(8)));
        assert!(!is_paste("Other", "V", None));
    }

    #[test]
    fn accessibility_alone_enables_direct_insertion() {
        assert_eq!(route(false, true), Access::Accessibility);
    }

    #[test]
    fn copying_is_only_required_if_both_permissions_are_missing() {
        assert_eq!(route(false, false), Access::CopyOnly);
        assert_eq!(route(true, false), Access::CommandV);
        assert_eq!(route(true, true), Access::CommandV);
    }
}
