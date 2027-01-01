import { Icon } from '../Icon';

interface CommandButtonProps {
  icon: string;
  label: string;
  disabled?: boolean;
  onClick: () => void;
}

/** Disabled, it stays focusable: a button that loses the focus takes the Escape key away from the sheet. */
export function CommandButton({ icon, label, disabled, onClick }: CommandButtonProps) {
  return (
    <button aria-disabled={disabled} onClick={disabled ? undefined : onClick}>
      <Icon path={icon} />
      {label}
    </button>
  );
}
